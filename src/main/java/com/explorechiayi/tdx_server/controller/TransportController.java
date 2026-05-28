package com.explorechiayi.tdx_server.controller;

import com.explorechiayi.tdx_server.service.TdxService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/transport") // 統一的前綴網址
public class TransportController {

    @Autowired
    private TdxService tdxService;

    // 1. 臺鐵即時到站看板
    // 測試：http://localhost:8080/api/transport/tra/liveboard/3160
    @GetMapping("/tra/liveboard/{stationId}")
    public List<Map<String, Object>> getTraLiveBoard(@PathVariable String stationId) {
        return tdxService.getTraLiveBoard(stationId);
    }

    // 2. 臺鐵 OD 查詢
    // 測試：http://localhost:8080/api/transport/tra/od?origin=3160&dest=3230&date=2026-05-29
    @GetMapping("/tra/od")
    public List<Map<String, Object>> getTraOD(
            @RequestParam String origin,
            @RequestParam String dest,
            @RequestParam String date) {
        return tdxService.getTraOD(origin, dest, date);
    }

    // 3. 高鐵 OD 查詢
    // 測試：http://localhost:8080/api/transport/thsr/od?origin=1040&dest=1000&date=2026-05-29 (嘉義1040 到 台北1000)
    @GetMapping("/thsr/od")
    public List<Map<String, Object>> getThsrOD(
            @RequestParam String origin,
            @RequestParam String dest,
            @RequestParam String date) {
        return tdxService.getThsrOD(origin, dest, date);
    }

    // 4. Youbike 即時車位
    // 測試：http://localhost:8080/api/transport/youbike
    @GetMapping("/youbike")
    public List<Map<String, Object>> getYoubike() {
        return tdxService.getYoubikeDynamic();
    }

    // 5. 公車預估到站
    // 測試：http://localhost:8080/api/transport/bus/Chiayi/中山幹線
    @GetMapping("/bus/{city}/{routeName}")
    public List<Map<String, Object>> getBus(
            @PathVariable String city, 
            @PathVariable String routeName) {
        return tdxService.getBusDynamic(city, routeName);
    }
}