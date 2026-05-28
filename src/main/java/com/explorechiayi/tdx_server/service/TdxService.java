package com.explorechiayi.tdx_server.service;

import com.explorechiayi.tdx_server.config.TdxConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Service
public class TdxService {

    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private String currentToken = "";

    // === 快取變數區 (紀錄最後抓取時間與資料) ===
    private long youbikeLastFetchTime = 0;
    private List<Map<String, Object>> youbikeCache = new ArrayList<>();

    // 取得 Token
    public void fetchToken() {
        String url = "https://tdx.transportdata.tw/auth/realms/TDXConnect/protocol/openid-connect/token";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        MultiValueMap<String, String> map = new LinkedMultiValueMap<>();
        map.add("grant_type", "client_credentials");
        map.add("client_id", TdxConfig.CLIENT_ID);
        map.add("client_secret", TdxConfig.CLIENT_SECRET);

        HttpEntity<MultiValueMap<String, String>> request = new HttpEntity<>(map, headers);
        try {
            ResponseEntity<String> response = restTemplate.postForEntity(url, request, String.class);
            JsonNode root = objectMapper.readTree(response.getBody());
            this.currentToken = root.get("access_token").asText();
            System.out.println("✅ 成功取得 TDX Token!");
        } catch (Exception e) {
            System.err.println("❌ 取得 Token 失敗: " + e.getMessage());
        }
    }

    // 共用 API 呼叫方法 (回傳 JsonNode 方便後續擷取欄位)
    private JsonNode callTdxApi(String apiUrl) {
        if (currentToken.isEmpty()) fetchToken();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(currentToken);
        HttpEntity<String> entity = new HttpEntity<>(headers);

        try {
            ResponseEntity<String> response = restTemplate.exchange(apiUrl, HttpMethod.GET, entity, String.class);
            return objectMapper.readTree(response.getBody());
        } catch (Exception e) {
            System.err.println("❌ 呼叫 TDX 失敗: " + e.getMessage());
            return null;
        }
    }

    // ==========================================
    // 🚌 1. 公車預估到站 (tdx_bus_dynamic)
    // ==========================================
    public List<Map<String, Object>> getBusDynamic(String city, String routeName) {
        String url = String.format("https://tdx.transportdata.tw/api/basic/v2/Bus/EstimatedTimeOfArrival/City/%s/%s?$format=JSON", city, routeName);
        JsonNode root = callTdxApi(url);
        List<Map<String, Object>> resultList = new ArrayList<>();

        if (root != null && root.isArray()) {
            for (JsonNode node : root) {
                Map<String, Object> bus = new HashMap<>();
                bus.put("RouteUID", node.path("RouteUID").asText());
                bus.put("StopUID", node.path("StopUID").asText());
                bus.put("StopStatus", node.path("StopStatus").asInt());
                bus.put("EstimateTime", node.has("EstimateTime") ? node.path("EstimateTime").asInt() : null);
                bus.put("CurrentStop", node.has("CurrentStop") ? node.path("CurrentStop").asText() : "-1");
                bus.put("StopCountDown", node.has("StopCountDown") ? node.path("StopCountDown").asInt() : null);
                bus.put("IsLastBus", node.path("IsLastBus").asBoolean(false));
                resultList.add(bus);
            }
        }
        return resultList;
    }

    // ==========================================
    // 🚲 2. YouBike 即時車位 (tdx_youbike_realtime)
    // ==========================================
    public List<Map<String, Object>> getYoubikeDynamic() {
        long currentTime = System.currentTimeMillis();
        // 60 秒快取保護機制
        if (currentTime - youbikeLastFetchTime < 60000 && !youbikeCache.isEmpty()) {
            return youbikeCache;
        }

        List<Map<String, Object>> resultList = new ArrayList<>();
        String[] cities = {"Chiayi", "ChiayiCounty"};

        for (String city : cities) {
            String url = String.format("https://tdx.transportdata.tw/api/basic/v2/Bike/Availability/City/%s?$format=JSON", city);
            JsonNode root = callTdxApi(url);
            if (root != null && root.isArray()) {
                for (JsonNode node : root) {
                    Map<String, Object> bike = new HashMap<>();
                    bike.put("station_uid", node.path("StationUID").asText());
                    bike.put("ServiceStatus", node.path("ServiceStatus").asText());
                    bike.put("AvailableReturnBikes", node.path("AvailableReturnBikes").asInt());
                    bike.put("GeneralBikes", node.path("AvailableRentBikesDetail").path("GeneralBikes").asInt(0));
                    bike.put("ElectricBikes", node.path("AvailableRentBikesDetail").path("ElectricBikes").asInt(0));
                    resultList.add(bike);
                }
            }
        }
        this.youbikeCache = resultList;
        this.youbikeLastFetchTime = currentTime;
        return resultList;
    }

    // ==========================================
    // 🚂 3. 台鐵即時看板 (tdx_tra_dynamic)
    // ==========================================
    public List<Map<String, Object>> getTraLiveBoard(String stationId) {
        String url = String.format("https://tdx.transportdata.tw/api/basic/v3/Rail/TRA/StationLiveBoard?$filter=StationID eq '%s'&$format=JSON", stationId);
        JsonNode root = callTdxApi(url);
        List<Map<String, Object>> resultList = new ArrayList<>();

        if (root != null && root.has("StationLiveBoards")) {
            for (JsonNode node : root.get("StationLiveBoards")) {
                Map<String, Object> train = new HashMap<>();
                train.put("train_no", node.path("TrainNo").asText());
                train.put("direction", node.path("Direction").asInt());
                train.put("train_type_name", node.path("TrainTypeName").path("Zh_tw").asText("未知車種"));
                train.put("delay_time", node.path("DelayTime").asInt(0));
                train.put("schedule_arrival_time", node.path("ScheduleArrivalTime").asText());
                train.put("schedule_departure_time", node.path("ScheduleDepartureTime").asText());
                resultList.add(train);
            }
        }
        return resultList;
    }

    // ==========================================
    // 🔍 4. 台鐵 OD 查詢篩選 (tdx_tra_api)
    // ==========================================
    public List<Map<String, Object>> getTraOD(String origin, String dest, String date) {
        String url = String.format("https://tdx.transportdata.tw/api/basic/v3/Rail/TRA/DailyTrainTimetable/OD/%s/to/%s/%s?$format=JSON", origin, dest, date);
        JsonNode root = callTdxApi(url);
        List<Map<String, Object>> resultList = new ArrayList<>();

        if (root != null && root.has("TrainTimetables")) {
            for (JsonNode node : root.get("TrainTimetables")) {
                Map<String, Object> train = new HashMap<>();
                JsonNode info = node.path("TrainInfo");
                JsonNode originStop = node.path("OriginStopTime");
                JsonNode destStop = node.path("DestinationStopTime");

                // 對齊規格書的 snake_case 命名
                train.put("train_no", info.path("TrainNo").asText());
                train.put("direction", info.path("Direction").asInt());
                train.put("train_type_name", info.path("TrainTypeName").path("Zh_tw").asText());
                train.put("starting_station_id", info.path("StartingStationID").asText());
                train.put("starting_station_name", info.path("StartingStationName").path("Zh_tw").asText());
                train.put("ending_station_id", info.path("EndingStationID").asText());
                train.put("ending_station_name", info.path("EndingStationName").path("Zh_tw").asText());
                train.put("departure_time", originStop.path("DepartureTime").asText()); // 上車時間
                train.put("arrival_time", destStop.path("ArrivalTime").asText());       // 下車時間
                resultList.add(train);
            }
        }
        return resultList;
    }

    // ==========================================
    // 🚄 5. 高鐵 OD 查詢篩選 (tdx_thsr_api)
    // ==========================================
    public List<Map<String, Object>> getThsrOD(String origin, String dest, String date) {
        // 高鐵的 v2 API URL 結構
        String url = String.format("https://tdx.transportdata.tw/api/basic/v2/Rail/THSR/DailyTimetable/OD/%s/to/%s/%s?$format=JSON", origin, dest, date);
        JsonNode root = callTdxApi(url);
        List<Map<String, Object>> resultList = new ArrayList<>();

        if (root != null && root.isArray()) {
            for (JsonNode node : root) {
                Map<String, Object> train = new HashMap<>();
                JsonNode info = node.path("DailyTrainInfo");
                JsonNode originStop = node.path("OriginStopTime");
                JsonNode destStop = node.path("DestinationStopTime");

                // 對齊規格書的 PascalCase 命名
                train.put("TrainNo", info.path("TrainNo").asText());
                train.put("Direction", info.path("Direction").asInt());
                train.put("StartingStationID", info.path("StartingStationID").asText());
                train.put("StartingStationName", info.path("StartingStationName").path("Zh_tw").asText());
                train.put("EndingStationID", info.path("EndingStationID").asText());
                train.put("EndingStationName", info.path("EndingStationName").path("Zh_tw").asText());
                train.put("StopSequence", originStop.path("StopSequence").asInt());
                train.put("StationID", originStop.path("StationID").asText()); // 上車站 ID
                train.put("StationName", originStop.path("StationName").path("Zh_tw").asText()); // 上車站名稱
                train.put("DepartureTime", originStop.path("DepartureTime").asText()); // 上車站發車時間
                train.put("ArrivalTime", destStop.path("ArrivalTime").asText()); // 下車站抵達時間
                
                resultList.add(train);
            }
        }
        return resultList;
    }
}