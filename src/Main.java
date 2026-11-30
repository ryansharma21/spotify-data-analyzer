/*
 * Use these commands to run the program:
 * javac -cp "lib/*" -d bin src/Main.java
 * java -cp "bin:lib/*" Main
 */
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.cdimascio.dotenv.Dotenv;
import java.io.OutputStream;
import java.io.PrintWriter;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import com.google.gson.JsonArray;
import java.util.Base64;
import java.io.BufferedWriter;
import java.io.FileWriter;

public class Main {
	public static PrintWriter fileWriter;

	public static void print(String text) {
		System.out.println(text);
		fileWriter.println(text);
	}

	public static void printSameLine(String text) {
		System.out.print(text);
		fileWriter.print(text);
	}

	public static void main(String[] args) throws Exception {
		Dotenv dotenv = Dotenv.load();

		fileWriter = new PrintWriter(new BufferedWriter(new FileWriter("output.txt", true)));

		String baseURL = "https://accounts.spotify.com/authorize";
		String clientId = URLEncoder.encode(dotenv.get("SPOTIFY_CLIENT_ID"), StandardCharsets.UTF_8);
		String redirectUri = URLEncoder.encode(dotenv.get("SPOTIFY_REDIRECT_URI"), StandardCharsets.UTF_8);
		String scopes = URLEncoder.encode("user-top-read user-read-recently-played", StandardCharsets.UTF_8);

		String fullURL = baseURL + "?client_id=" + clientId + "&response_type=code&redirect_uri=" + redirectUri
				+ "&scope=" + scopes;

		CompletableFuture<String> resultFuture = new CompletableFuture<>();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 8888), 0);

		server.createContext("/callback", exchange -> {
			String query = exchange.getRequestURI().getQuery();
			String response = "Got it! You can close this tab.";
			exchange.sendResponseHeaders(200, response.length());
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(response.getBytes());
			}
			resultFuture.complete(query);
		});

		server.start();

		System.out.println("Full URL (copy and paste into browser): " + fullURL);
		String capturedQuery = resultFuture.get();
		// System.out.println("Captured query: " + capturedQuery);
		String code = null;
		if (capturedQuery != null) {
			for (String pair : capturedQuery.split("&")) {
				String[] parts = pair.split("=", 2);
				if (parts.length == 2 && parts[0].equals("code")) {
					code = parts[1];
					break;
				}
			}
		}
		// System.out.println("Authorization code: " + code);

		server.stop(0);

		String apiKey = dotenv.get("SPOTIFY_CLIENT_ID");
		String apiSecret = dotenv.get("SPOTIFY_CLIENT_SECRET");

		String credentials = apiKey + ":" + apiSecret;
		String encodedAuth = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
		String formBody = "grant_type=authorization_code&code=" + code + "&redirect_uri=" + redirectUri;
		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create("https://accounts.spotify.com/api/token"))
				.header("Authorization", "Basic " + encodedAuth)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(formBody))
				.build();

		HttpClient client = HttpClient.newHttpClient();
		HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) {
			System.out.println("Error retrieving access token: " + response.statusCode());
			System.out.println(response.body());
			fileWriter.close();
			return;
		}

		JsonObject jsonObject = JsonParser.parseString(response.body()).getAsJsonObject();
		String token = jsonObject.get("access_token").getAsString();

		getTopArtists(token);
		print("");
		getTopTracks(token);
		print("");
		getRecentlyPlayed(token);

		// getTopTracks("bad-token");
		// System.out.println();
		// getTopArtists("bad-token");
		// System.out.println();

		fileWriter.close();
	}

	public static void getTopArtists(String token) throws Exception {
		String userResponseBody = sendGetRequest("https://api.spotify.com/v1/me/top/artists?limit=20", token);
		if (userResponseBody == null) {
			print("Failed to retrieve top artists.");
			return;
		}

		JsonObject topArtistsJson = JsonParser.parseString(userResponseBody)
				.getAsJsonObject();
		JsonArray itemsArray = topArtistsJson.getAsJsonArray("items");

		print("Your Top Artists:");
		for (int i = 0; i < itemsArray.size(); i++) {
			JsonObject artist = itemsArray.get(i).getAsJsonObject();
			String name = artist.get("name").getAsString();

			print((i + 1) + ". " + name);
		}
	}

	public static void getTopTracks(String token) throws Exception {
		String userResponseBody = sendGetRequest("https://api.spotify.com/v1/me/top/tracks?limit=20", token);
		if (userResponseBody == null) {
			print("Failed to retrieve top tracks.");
			return;
		}

		JsonObject topTracksJson = JsonParser.parseString(userResponseBody)
				.getAsJsonObject();
		JsonArray itemsArray = topTracksJson.getAsJsonArray("items");

		print("Your Top Tracks:");
		for (int i = 0; i < itemsArray.size(); i++) {
			JsonObject track = itemsArray.get(i).getAsJsonObject();
			String name = track.get("name").getAsString();

			JsonArray artists = track.getAsJsonArray("artists");
			String artistNames = "";
			for (int j = 0; j < artists.size(); j++) {
				JsonObject artist = artists.get(j).getAsJsonObject();
				artistNames += artist.get("name").getAsString();
				if (j != artists.size() - 1) {
					artistNames += ", ";
				}
			}

			long duration = track.get("duration_ms").getAsLong();
			long minutes = duration / 60000;
			long seconds = (duration % 60000) / 1000;

			String trackLength = "";
			trackLength += minutes + ":";
			if (seconds < 10) {
				trackLength += "0";
			}
			trackLength += seconds;
			print((i + 1) + ". " + name + " by " + artistNames + " (" + trackLength + ")");

		}
	}

	public static void getRecentlyPlayed(String token) throws Exception {
		String userResponseBody = sendGetRequest("https://api.spotify.com/v1/me/player/recently-played?limit=40",
				token);
		if (userResponseBody == null) {
			print("Failed to retrieve recently played tracks.");
			return;
		}

		JsonObject recentlyPlayedJson = JsonParser.parseString(userResponseBody)
				.getAsJsonObject();
		JsonArray itemsArray = recentlyPlayedJson.getAsJsonArray("items");
		print("Your Recently Played Tracks:");

		for (int i = 0; i < itemsArray.size(); i++) {
			JsonObject item = itemsArray.get(i).getAsJsonObject();
			JsonObject track = item.getAsJsonObject("track");

			String name = track.get("name").getAsString();

			JsonArray artists = track.getAsJsonArray("artists");
			String artistNames = "";
			for (int j = 0; j < artists.size(); j++) {
				JsonObject artist = artists.get(j).getAsJsonObject();
				artistNames += artist.get("name").getAsString();
				if (j != artists.size() - 1) {
					artistNames += ", ";
				}
			}

			printSameLine((i + 1) + ". " + name + " by " + artistNames + " played ");

			String playedAt = item.get("played_at").getAsString();
			long playedAtMillis = java.time.Instant.parse(playedAt).toEpochMilli(); // used AI to convert into
																					// milliseconds

			long difference = System.currentTimeMillis() - playedAtMillis;

			if (difference / 1000 < 60) {
				print(difference / 1000 + " seconds ago");
			} else if (difference / 60000 < 60) {
				print(difference / 60000 + " minutes ago");
			} else if (difference / 3600000 < 24) {
				print(difference / 3600000 + " hours ago");
			} else {
				print(difference / 86400000 + " days ago");
			}
		}
	}

	public static String sendGetRequest(String url, String token) {
		try {
			HttpRequest userRequest = HttpRequest.newBuilder()
					.uri(URI.create(url))
					.header("Authorization", "Bearer " + token)
					.GET()
					.build();

			HttpClient userClient = HttpClient.newHttpClient();
			HttpResponse<String> userResponse = userClient.send(
					userRequest, HttpResponse.BodyHandlers.ofString());

			int status = userResponse.statusCode();
			if (status != 200) {
				System.out.println("Error retrieving data: " + status);
				System.out.println(userResponse.body());
				return null;
			}
			return userResponse.body();
		} catch (Exception e) {
			e.printStackTrace();
			return null;
		}
	}
}
