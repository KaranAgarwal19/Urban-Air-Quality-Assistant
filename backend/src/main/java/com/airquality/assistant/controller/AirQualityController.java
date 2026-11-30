package com.airquality.assistant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "http://localhost:5173")
public class AirQualityController {

    @Value("${gemini.api.key:}")
    private String geminiApiKey;

    private final RestClient restClient = RestClient.create();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final Map<String, String> CITY_ALIASES = Map.of(
            "gurgaon", "Gurugram",
            "bangalore", "Bengaluru",
            "bombay", "Mumbai",
            "calcutta", "Kolkata",
            "madras", "Chennai",
            "poona", "Pune",
            "peking", "Beijing",
            "new york city", "New York"
    );

    @GetMapping("/aqi")
    public ResponseEntity<?> getAirQuality(@RequestParam(defaultValue = "Delhi") String city) {
        try {
            String trimmed = city.trim();
            String normalizedCity = CITY_ALIASES.getOrDefault(trimmed.toLowerCase(), trimmed);
            String encodedCity = URLEncoder.encode(normalizedCity, StandardCharsets.UTF_8);
            String geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=" + encodedCity + "&count=5&language=en&format=json";
            String geoResponse = restClient.get().uri(geoUrl).retrieve().body(String.class);
            JsonNode geoJson = objectMapper.readTree(geoResponse);

            if (!geoJson.has("results") || geoJson.get("results").isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "City not found: " + city));
            }

            // Pick the result with the highest population so major cities are preferred over small towns
            JsonNode location = geoJson.get("results").get(0);
            long maxPop = location.has("population") ? location.get("population").asLong(0) : 0;
            for (JsonNode candidate : geoJson.get("results")) {
                long pop = candidate.has("population") ? candidate.get("population").asLong(0) : 0;
                if (pop > maxPop) {
                    maxPop = pop;
                    location = candidate;
                }
            }
            double lat = location.get("latitude").asDouble();
            double lon = location.get("longitude").asDouble();
            String resolvedName = location.get("name").asText();
            String country = location.has("country") ? location.get("country").asText() : "";

            String aqiUrl = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + lat + "&longitude=" + lon +
                    "&current=us_aqi,pm10,pm2_5,carbon_monoxide,nitrogen_dioxide";
            String aqiResponse = restClient.get().uri(aqiUrl).retrieve().body(String.class);
            JsonNode aqiJson = objectMapper.readTree(aqiResponse);
            JsonNode current = aqiJson.get("current");

            int usAqi = current.has("us_aqi") ? current.get("us_aqi").asInt() : 0;
            double pm25 = current.has("pm2_5") ? current.get("pm2_5").asDouble() : 0.0;
            double pm10 = current.has("pm10") ? current.get("pm10").asDouble() : 0.0;
            int indianAqi = calculateIndianAqi(pm25, pm10);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("city", resolvedName);
            result.put("country", country);
            result.put("latitude", lat);
            result.put("longitude", lon);
            result.put("usAqi", usAqi);
            result.put("indianAqi", indianAqi);
            result.put("pm25", pm25);
            result.put("pm10", pm10);
            result.put("category", getIndianAqiCategory(indianAqi));

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to fetch AQI: " + e.getMessage()));
        }
    }

    @PostMapping("/recommendations")
    public ResponseEntity<?> getRecommendations(@RequestBody Map<String, Object> payload) {
        String city = String.valueOf(payload.getOrDefault("city", "your city"));
        int aqi = Integer.parseInt(String.valueOf(payload.getOrDefault("usAqi", 150)));
        String commute = String.valueOf(payload.getOrDefault("commute", "Car"));
        String heating = String.valueOf(payload.getOrDefault("heating", "Electric"));
        String sensitivities = String.valueOf(payload.getOrDefault("sensitivities", "None"));

        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            return ResponseEntity.ok(buildFallbackRecommendations(city, aqi, commute, heating, sensitivities));
        }

        try {
            String prompt = String.format(
                    "You are an Urban Air Quality Assistant helping families and communities navigate severe winter smog.\n" +
                    "Context:\n- Location: %s\n- Current US AQI: %d (%s)\n- Commute Mode: %s\n- Home Heating/Cooking: %s\n- Family Health Sensitivities: %s\n\n" +
                    "Respond ONLY with valid JSON (no markdown fences) matching this exact structure:\n" +
                    "{\n" +
                    "  \"dailyRoutines\": [{\"title\": \"...\", \"description\": \"...\", \"impact\": \"...\"}],\n" +
                    "  \"indoorHacks\": [{\"title\": \"...\", \"description\": \"...\", \"impact\": \"...\"}],\n" +
                    "  \"sustainableAlternatives\": [{\"title\": \"...\", \"description\": \"...\", \"impact\": \"...\"}],\n" +
                    "  \"impactSummary\": \"A concise 2-sentence summary explaining the direct health and emission impact of these choices.\"\n" +
                    "}",
                    city, aqi, getAqiCategory(aqi), commute, heating, sensitivities
            );

            String aiText = callGemini(prompt);
            aiText = aiText.replaceAll("(?s)^```json\\s*", "").replaceAll("(?s)```\\s*$", "").trim();
            JsonNode parsed = objectMapper.readTree(aiText);
            return ResponseEntity.ok(parsed);
        } catch (Exception e) {
            return ResponseEntity.ok(buildFallbackRecommendations(city, aqi, commute, heating, sensitivities));
        }
    }

    @PostMapping("/chat")
    public ResponseEntity<?> chat(@RequestBody Map<String, Object> payload) {
        String question = String.valueOf(payload.getOrDefault("question", ""));
        String city = String.valueOf(payload.getOrDefault("city", "your city"));
        int aqi = Integer.parseInt(String.valueOf(payload.getOrDefault("usAqi", 150)));

        if (question.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Question cannot be empty"));
        }

        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            return ResponseEntity.ok(Map.of(
                    "reply",
                    String.format("In %s (current US AQI: %d - %s), it is best to limit prolonged outdoor exertion, keep windows sealed during peak smog hours, and use HEPA or DIY box-fan filtration indoors. (Set GEMINI_API_KEY in your environment for live GenAI responses.)",
                            city, aqi, getAqiCategory(aqi))
            ));
        }

        try {
            String prompt = String.format(
                    "You are an Urban Air Quality Assistant. The user is in %s where the current US AQI is %d (%s). " +
                    "Answer their question concisely, practically, and clearly explain the health or emission impact.\n\nQuestion: %s",
                    city, aqi, getAqiCategory(aqi), question
            );
            String reply = callGemini(prompt);
            return ResponseEntity.ok(Map.of("reply", reply));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", "AI request failed: " + e.getMessage()));
        }
    }

    private String callGemini(String prompt) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + geminiApiKey;
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))
        );
        String response = restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);

        JsonNode root = objectMapper.readTree(response);
        return root.path("candidates").get(0).path("content").path("parts").get(0).path("text").asText();
    }

    private String getAqiCategory(int aqi) {
        if (aqi <= 50) return "Good";
        if (aqi <= 100) return "Moderate";
        if (aqi <= 150) return "Unhealthy for Sensitive Groups";
        if (aqi <= 200) return "Unhealthy";
        if (aqi <= 300) return "Very Unhealthy";
        return "Hazardous";
    }

    private int calculateIndianAqi(double pm25, double pm10) {
        int subPm25 = calcSubIndex(pm25, new double[]{0, 30, 60, 90, 120, 250}, new int[]{0, 50, 100, 200, 300, 400, 500});
        int subPm10 = calcSubIndex(pm10, new double[]{0, 50, 100, 250, 350, 430}, new int[]{0, 50, 100, 200, 300, 400, 500});
        return Math.max(subPm25, subPm10);
    }

    private int calcSubIndex(double val, double[] cLow, int[] iLow) {
        if (val <= 0) return 0;
        for (int i = 0; i < cLow.length - 1; i++) {
            if (val <= cLow[i + 1]) {
                return (int) Math.round(((iLow[i + 1] - iLow[i]) / (cLow[i + 1] - cLow[i])) * (val - cLow[i]) + iLow[i]);
            }
        }
        double lastC = cLow[cLow.length - 1];
        return Math.min(500, (int) Math.round(401 + (val - lastC) * (99.0 / lastC)));
    }

    private String getIndianAqiCategory(int aqi) {
        if (aqi <= 50) return "Good";
        if (aqi <= 100) return "Satisfactory";
        if (aqi <= 200) return "Moderately Polluted";
        if (aqi <= 300) return "Poor";
        if (aqi <= 400) return "Very Poor";
        return "Severe";
    }

    private Map<String, Object> buildFallbackRecommendations(String city, int aqi, String commute, String heating, String sensitivities) {
        Map<String, Object> commuteTip;
        switch (commute) {
            case "Two-Wheeler":
                commuteTip = Map.of(
                        "title", "Wear an N95/FFP2 Mask & Avoid Peak Traffic",
                        "description", "Two-wheeler riders in " + city + " inhale 2-3x more exhaust PM2.5 than enclosed commuters. Use a snug N95 mask and take side streets away from diesel buses.",
                        "impact", "Cuts direct roadside PM2.5 inhalation by ~80%."
                );
                break;
            case "Public Transit":
                commuteTip = Map.of(
                        "title", "Choose AC Metro/Electric Bus & Walk Off-Peak",
                        "description", "Your public transit habit already lowers emissions in " + city + ". Prefer closed AC metro cars over open-window buses and time station walks for mid-afternoon.",
                        "impact", "Saves ~2.4 kg CO2 per day compared to solo driving."
                );
                break;
            case "Work from Home":
                commuteTip = Map.of(
                        "title", "Zero-Commute Advantage: Optimize Home Air",
                        "description", "Working from home in " + city + " eliminates rush-hour smog exposure. Keep your workspace door closed with a purifier running and batch-errands into one afternoon trip.",
                        "impact", "Eliminates ~100% of daily commute emissions and peak traffic exposure."
                );
                break;
            default: // Car
                commuteTip = Map.of(
                        "title", "Use Recirculation Mode & Carpool Twice a Week",
                        "description", "In " + city + " traffic, switch your car AC to 'recirculate' so cabin air isn't pulled from exhaust fumes, and carpool or take metro 2 days a week.",
                        "impact", "Cuts cabin PM2.5 by ~50% and saves ~3.6 kg CO2/week."
                );
                break;
        }

        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("dailyRoutines", List.of(
                Map.of("title", "Shift Outdoor Activity to Mid-Afternoon",
                        "description", "Avoid early morning and late evening outdoor exercise in " + city + " when winter temperature inversions trap smog near ground level.",
                        "impact", "Reduces inhaled PM2.5 dose by up to 40%."),
                commuteTip
        ));
        fallback.put("indoorHacks", List.of(
                Map.of("title", "DIY Corsi-Rosenthal Air Purifier",
                        "description", "Tape four MERV-13 filters to a standard box fan for an affordable, high-efficiency indoor air cleaner.",
                        "impact", "Lowers indoor PM2.5 by 60-80% in a single room."),
                Map.of("title", "Smart Ventilation Window",
                        "description", "Keep windows closed during peak smog; ventilate briefly only when outdoor AQI dips.",
                        "impact", "Prevents outdoor particulates from accumulating indoors.")
        ));
        fallback.put("sustainableAlternatives", List.of(
                Map.of("title", "Cleaner Heating & Cooking",
                        "description", "Since you use " + heating + ", ensure exhaust fans are vented outdoors and consider induction/electric alternatives.",
                        "impact", "Eliminates indoor NO2 and fine particulate spikes.")
        ));
        fallback.put("impactSummary", String.format(
                "With %s currently at US AQI %d (%s) and family sensitivities (%s), combining indoor filtration with off-peak outdoor scheduling protects lung health while cutting household emissions.",
                city, aqi, getAqiCategory(aqi), sensitivities));
        return fallback;
    }
}
