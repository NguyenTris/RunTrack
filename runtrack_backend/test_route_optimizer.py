import math
import pytest

import drawing_snap
import road_routing
import route_optimizer
from schemas import RoutePoint


def _build_osrm_route(distance_m: float, steps: list[dict], coords: list[list[float]]) -> dict:
    return {
        "distance": distance_m,
        "geometry": {"coordinates": coords},
        "legs": [{"steps": steps}],
    }


def _sample_geojson_line() -> list[list[float]]:
    return [
        [106.8030, 10.8700],
        [106.8030, 10.8720],
        [106.8050, 10.8720],
        [106.8050, 10.8740],
    ]


def test_preserve_road_geometry_keeps_corner_and_drops_collinear():
    assert route_optimizer.preserve_road_geometry([]) == []
    one = route_optimizer.preserve_road_geometry([(10.87, 106.803)])
    assert one == [RoutePoint(lat=10.87, lng=106.803)]
    two = route_optimizer.preserve_road_geometry([(10.87, 106.803), (10.872, 106.803)])
    assert len(two) == 2

    # Khúc cua vuông 90 độ kèm điểm trùng lặp và điểm thẳng hàng
    coords = [
        (10.8700, 106.8030),
        (10.8700, 106.8030),  # trùng lặp
        (10.8710, 106.8030),  # thẳng hàng
        (10.8720, 106.8030),  # góc cua 90 độ
        (10.8720, 106.8040),  # thẳng hàng
        (10.8720, 106.8050),
    ]
    preserved = route_optimizer.preserve_road_geometry(coords, tolerance_m=1.5)
    assert len(preserved) == 3
    assert preserved[0] == RoutePoint(lat=10.87, lng=106.803)
    assert preserved[1] == RoutePoint(lat=10.872, lng=106.803)
    assert preserved[2] == RoutePoint(lat=10.872, lng=106.805)


def test_preserve_road_geometry_respects_max_points_cap():
    zigzag = [
        (10.8700 + i * 0.0002, 106.8030 + (0.0004 if i % 2 else 0.0))
        for i in range(60)
    ]
    capped = route_optimizer.preserve_road_geometry(zigzag, tolerance_m=1.0, max_points=12)
    assert len(capped) <= 12
    assert capped[0] == RoutePoint(lat=round(zigzag[0][0], 6), lng=round(zigzag[0][1], 6))
    assert capped[-1] == RoutePoint(lat=round(zigzag[-1][0], 6), lng=round(zigzag[-1][1], 6))


def test_prune_redundant_segments_removes_spur_and_micro_loop():
    short_pts = [(10.87, 106.803), (10.871, 106.803), (10.872, 106.803)]
    unchanged, count_short = route_optimizer.prune_redundant_segments(short_pts)
    assert unchanged == short_pts and count_short == 0

    # Tuyến có nhánh cụt đi vào 40m rồi quay ra tại cùng ngã rẽ
    with_spur = [
        (10.8700, 106.8030),
        (10.8710, 106.8030),  # ngã rẽ
        (10.8710, 106.8034),  # đi vào nhánh cụt (~44m)
        (10.8710, 106.80302),  # quay ra gần ngã rẽ (~2m)
        (10.8720, 106.8030),
        (10.8730, 106.8030),
    ]
    pruned, pruned_count = route_optimizer.prune_redundant_segments(with_spur)
    assert pruned_count > 0
    assert len(pruned) < len(with_spur)
    assert (10.8710, 106.8034) not in pruned

    # Vòng xoắn siêu nhỏ (micro-loop) dọc tuyến
    with_loop = [
        (10.8700, 106.8030),
        (10.8710, 106.8030),
        (10.8712, 106.8032),
        (10.8710, 106.8033),
        (10.87101, 106.80302),
        (10.8725, 106.8030),
    ]
    pruned_loop, loop_count = route_optimizer.prune_redundant_segments(with_loop)
    assert loop_count > 0
    assert len(pruned_loop) < len(with_loop)


def test_prune_redundant_segments_keeps_clean_straight_route():
    clean_line = [
        (10.8700 + i * 0.001, 106.8030)
        for i in range(8)
    ]
    cleaned, count = route_optimizer.prune_redundant_segments(clean_line)
    assert count == 0
    assert cleaned == clean_line


def test_score_and_select_osrm_route_shortest_vs_low_traffic():
    coords = _sample_geojson_line()
    highway_route = _build_osrm_route(
        1000.0,
        [
            {"name": "Quốc lộ 1A", "ref": "QL1A", "distance": 600.0, "mode": "walking"},
            {"name": "Đại lộ Phạm Văn Đồng", "ref": "", "distance": 400.0, "mode": "walking"},
        ],
        coords,
    )
    quiet_route = _build_osrm_route(
        1250.0,
        [
            {"name": "Đường nội bộ Công viên Gia Định", "ref": "", "distance": 800.0, "mode": "foot"},
            {"name": "Phố đi bộ Nguyễn Huệ", "ref": "", "distance": 450.0, "mode": "walking"},
        ],
        coords,
    )
    express_route = _build_osrm_route(
        1050.0,
        [{"name": "Cao tốc Long Thành", "ref": "CT01", "distance": 1050.0, "mode": "walking"}],
        coords,
    )

    best_short = route_optimizer.select_best_osrm_route(
        [quiet_route, highway_route, express_route], route_mode="shortest"
    )
    assert best_short is highway_route

    best_quiet = route_optimizer.select_best_osrm_route(
        [highway_route, express_route, quiet_route], route_mode="low_traffic"
    )
    assert best_quiet is quiet_route

    assert math.isinf(route_optimizer.score_osrm_route({"distance": 0.0}, "shortest"))
    with pytest.raises(ValueError):
        route_optimizer.select_best_osrm_route([], route_mode="shortest")


def test_scale_shape_coords_preserves_centroid_ratio_and_boundaries():
    assert route_optimizer.scale_shape_coords([], 1.5) == []
    single = [(10.87, 106.803)]
    assert route_optimizer.scale_shape_coords(single, 2.0) == single

    square = [
        (10.8700, 106.8000),
        (10.8720, 106.8000),
        (10.8720, 106.8020),
        (10.8700, 106.8020),
        (10.8700, 106.8000),
    ]
    assert route_optimizer.scale_shape_coords(square, 0.0) == square
    assert route_optimizer.scale_shape_coords(square, -1.2) == square

    scaled = route_optimizer.scale_shape_coords(square, 2.0)
    assert len(scaled) == len(square)
    assert scaled[0] == scaled[-1]

    orig_base = square[:-1]
    scaled_base = scaled[:-1]
    orig_c_lat = sum(p[0] for p in orig_base) / len(orig_base)
    orig_c_lon = sum(p[1] for p in orig_base) / len(orig_base)
    scaled_c_lat = sum(p[0] for p in scaled_base) / len(scaled_base)
    scaled_c_lon = sum(p[1] for p in scaled_base) / len(scaled_base)
    assert abs(orig_c_lat - scaled_c_lat) < 1e-5
    assert abs(orig_c_lon - scaled_c_lon) < 1e-5

    orig_len = road_routing.compute_path_distance_km(square)
    scaled_len = road_routing.compute_path_distance_km(scaled)
    assert abs((scaled_len / orig_len) - 2.0) < 0.02


def _sample_square_draw_points() -> list[dict]:
    return [
        {"lat": 10.8700, "lng": 106.8030},
        {"lat": 10.8720, "lng": 106.8030},
        {"lat": 10.8720, "lng": 106.8050},
        {"lat": 10.8700, "lng": 106.8050},
    ]


def test_match_drawing_api_shortest_and_low_traffic(client, monkeypatch):
    seen_modes: list[str] = []

    async def fake_snapped(client_arg, waypoints, route_mode="shortest", prune_redundant=True):
        seen_modes.append(route_mode)
        pts = [RoutePoint(lat=la, lng=lo) for la, lo in waypoints]
        return 1450.0, pts, 0

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", fake_snapped)
    raw_pts = _sample_square_draw_points()

    res_short = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": True, "route_mode": "shortest"},
    )
    assert res_short.status_code == 200
    assert res_short.json()["route_mode"] == "shortest"
    assert res_short.json()["snapped"] is True

    res_low = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": True, "route_mode": "low_traffic"},
    )
    assert res_low.status_code == 200
    assert res_low.json()["route_mode"] == "low_traffic"
    assert "ít xe cộ" in (res_low.json()["optimization_note"] or "").lower()
    assert seen_modes == ["shortest", "low_traffic"]


def test_match_drawing_api_shape_distance_convergence(client, monkeypatch):
    scale_spans: list[float] = []

    async def fake_snapped(client_arg, waypoints, route_mode="shortest", prune_redundant=True):
        span_m = road_routing.compute_path_distance_km(waypoints) * 1000.0
        scale_spans.append(span_m)
        pts = [RoutePoint(lat=la, lng=lo) for la, lo in waypoints]
        return span_m * 3.0, pts, 0

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", fake_snapped)
    res_shape = client.post(
        "/gps-art/match-drawing",
        json={
            "points": _sample_square_draw_points(),
            "snap_to_road": True,
            "route_mode": "shape_distance",
            "target_distance_km": 4.0,
        },
    )
    assert res_shape.status_code == 200
    body = res_shape.json()
    assert body["route_mode"] == "shape_distance"
    assert body["target_distance_km"] == 4.0
    assert abs(body["distance_km"] - 4.0) <= 0.35
    assert len(scale_spans) >= 2


def test_match_drawing_api_prune_redundant_toggle(client, monkeypatch):
    raw_pts = [
        {"lat": 10.8700, "lng": 106.8030},
        {"lat": 10.8730, "lng": 106.8030},
        {"lat": 10.8730, "lng": 106.8060},
    ]
    sample_pts = [
        RoutePoint(lat=10.8700, lng=106.8030),
        RoutePoint(lat=10.8730, lng=106.8030),
        RoutePoint(lat=10.8730, lng=106.8060),
    ]

    async def fake_snapped(client_arg, waypoints, route_mode="shortest", prune_redundant=True):
        pruned = 2 if prune_redundant else 0
        dist_m = 900.0 if prune_redundant else 1080.0
        return dist_m, sample_pts, pruned

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", fake_snapped)

    res_on = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": True, "prune_redundant": True},
    )
    assert res_on.status_code == 200
    assert res_on.json()["pruned_segments"] == 2
    assert "2 đoạn thừa" in (res_on.json()["optimization_note"] or "")

    res_off = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": True, "prune_redundant": False},
    )
    assert res_off.status_code == 200
    assert res_off.json()["pruned_segments"] == 0
    assert res_off.json()["distance_km"] == 1.08


def test_match_drawing_api_validation_422(client):
    pts = [{"lat": 10.8700, "lng": 106.8030}, {"lat": 10.8720, "lng": 106.8050}]

    bad_mode = client.post(
        "/gps-art/match-drawing",
        json={"points": pts, "route_mode": "fastest_car"},
    )
    assert bad_mode.status_code == 422

    too_short_km = client.post(
        "/gps-art/match-drawing",
        json={"points": pts, "route_mode": "shape_distance", "target_distance_km": 0.2},
    )
    assert too_short_km.status_code == 422

    too_long_km = client.post(
        "/gps-art/match-drawing",
        json={"points": pts, "route_mode": "shape_distance", "target_distance_km": 50.5},
    )
    assert too_long_km.status_code == 422


def test_get_gps_art_routes_low_traffic_and_target_distance_first(client, monkeypatch):
    road_routing._route_cache.clear()
    captured_modes: list[str] = []
    sample_pts = [RoutePoint(lat=10.870 + i * 0.0005, lng=106.803 + i * 0.0005) for i in range(6)]

    async def fake_foot_route(
        client_arg,
        waypoints,
        min_distance_m=400.0,
        route_mode="shortest",
        prune_redundant=True,
    ):
        captured_modes.append(route_mode)
        span_km = road_routing.compute_path_distance_km(waypoints)
        return max(min_distance_m, span_km * 1200.0), sample_pts

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_foot_route)

    res = client.get(
        "/gps-art/routes?lat=10.87&lon=106.803&city=Thủ Đức"
        "&route_mode=low_traffic&target_distance_km=4.5"
    )
    assert res.status_code == 200
    routes = res.json()
    assert len(routes) == 5
    assert routes[0]["id"] == 100
    assert routes[0]["icon_key"] == "target"
    assert "4.5km" in routes[0]["name"]
    assert "4.5K" not in routes[0]["name"]
    assert all("km" in r["name"].lower() and not r["name"].endswith("K") for r in routes)
    assert abs(routes[0]["distance_km"] - 4.5) <= 0.4
    assert captured_modes and all(mode == "low_traffic" for mode in captured_modes)

    bad_mode = client.get("/gps-art/routes?lat=10.87&lon=106.803&route_mode=shape_distance")
    assert bad_mode.status_code == 422
    bad_target = client.get("/gps-art/routes?lat=10.87&lon=106.803&target_distance_km=0.1")
    assert bad_target.status_code == 422


def test_rank_loop_candidate_three_tier_priority():
    start_lat, start_lon = 10.8700, 106.8030
    closed_pts = [RoutePoint(lat=10.8700, lng=106.8030), RoutePoint(lat=10.8701, lng=106.8030)]
    far_end_pts = [RoutePoint(lat=10.8700, lng=106.8030), RoutePoint(lat=10.8750, lng=106.8030)]
    r_closed_busy = route_optimizer.rank_loop_candidate(start_lat, start_lon, closed_pts, 5.4, 5.0, 1.4)
    r_open_quiet = route_optimizer.rank_loop_candidate(start_lat, start_lon, far_end_pts, 5.0, 5.0, 0.8)
    r_closed_quiet = route_optimizer.rank_loop_candidate(start_lat, start_lon, closed_pts, 5.2, 5.0, 0.85)
    r_closed_quiet_exact = route_optimizer.rank_loop_candidate(start_lat, start_lon, closed_pts, 5.02, 5.0, 0.85)
    assert r_closed_busy < r_open_quiet
    assert r_closed_quiet < r_closed_busy
    assert r_closed_quiet_exact < r_closed_quiet


def test_prune_redundant_segments_deep_400m_spur_two_lane_and_uturn():
    # Nhánh cụt dài ~400m (hẻm sâu ~200m một chiều) trên tuyến chính ~1.3km
    deep_spur_route = [
        (10.8700, 106.8030),
        (10.8730, 106.8030),
        (10.8750, 106.8030),    # ngã rẽ vào hẻm
        (10.8750, 106.8039),    # 100m vào hẻm
        (10.8750, 106.80483),   # đỉnh hẻm ~200m
        (10.8750, 106.8039),    # quay ra 100m
        (10.8750, 106.80302),   # về gần ngã rẽ (~2m)
        (10.8780, 106.8030),
        (10.8820, 106.8030),
    ]
    pruned_deep, deep_count = route_optimizer.prune_redundant_segments(deep_spur_route)
    assert deep_count >= 1
    assert (10.8750, 106.80483) not in pruned_deep

    # Nhánh 2 làn song song lệch ~20m (~160m đi + ~160m về)
    two_lane_spur = [
        (10.8700, 106.8030),
        (10.8730, 106.8030),
        (10.8750, 106.8030),
        (10.8750, 106.8045),    # đi vào ~164m
        (10.87518, 106.8045),   # sang làn đối diện (~20m)
        (10.87518, 106.8030),   # quay về lệch ~20m so với ngã rẽ
        (10.8785, 106.8030),
        (10.8820, 106.8030),
    ]
    pruned_lane, lane_count = route_optimizer.prune_redundant_segments(two_lane_spur)
    assert lane_count >= 1
    assert (10.8750, 106.8045) not in pruned_lane

    # Đỉnh U-turn góc gấp > 140° (chân mở rộng > 28m để kiểm thử nhánh _prune_uturn_spikes)
    uturn_spike = [
        (10.8700, 106.8030),
        (10.8730, 106.8030),
        (10.8734, 106.8034),    # rẽ chéo lên rồi quay đầu gấp > 150°
        (10.87305, 106.80338),  # cách (10.8730, 106.8030) ~42m (> 28m)
        (10.8760, 106.80338),
        (10.8800, 106.80338),
    ]
    pruned_uturn, uturn_count = route_optimizer.prune_redundant_segments(uturn_spike)
    assert uturn_count >= 1
    assert (10.8734, 106.8034) not in pruned_uturn


def test_prune_redundant_segments_preserves_main_closed_loop():
    # Vòng khép kín hình vuông ~440m mỗi cạnh (~1.76km) phải được bảo toàn hoàn toàn
    closed_loop = [
        (10.8700, 106.8030),
        (10.8720, 106.8030),
        (10.8740, 106.8030),
        (10.8740, 106.8050),
        (10.8740, 106.8070),
        (10.8720, 106.8070),
        (10.8700, 106.8070),
        (10.8700, 106.8050),
        (10.8700, 106.8030),
    ]
    kept, count = route_optimizer.prune_redundant_segments(closed_loop)
    assert count == 0
    assert kept == closed_loop


def test_rank_loop_candidate_penalizes_distance_bloat():
    start_lat, start_lon = 10.8700, 106.8030
    closed_pts = [RoutePoint(lat=10.8700, lng=106.8030), RoutePoint(lat=10.8701, lng=106.8030)]

    # Tuyến đóng vòng gần mục tiêu 5km (sai số 6%) dù giao thông hơi đông hơn
    near_target_busy = route_optimizer.rank_loop_candidate(
        start_lat, start_lon, closed_pts, actual_km=5.3, target_km=5.0, traffic_ratio=1.25
    )
    # Tuyến đóng vòng yên tĩnh nhưng phình cự ly lên 9.0km (sai số 80% > 45%)
    bloated_quiet = route_optimizer.rank_loop_candidate(
        start_lat, start_lon, closed_pts, actual_km=9.0, target_km=5.0, traffic_ratio=0.75
    )
    # Tuyến phình cự ly cực lớn 12.0km phải bị phạt nặng hơn nữa
    extreme_bloated = route_optimizer.rank_loop_candidate(
        start_lat, start_lon, closed_pts, actual_km=12.0, target_km=5.0, traffic_ratio=0.75
    )
    assert near_target_busy[0] == 0
    assert bloated_quiet[0] > 0
    assert near_target_busy < bloated_quiet < extreme_bloated
