import pytest

import drawing_snap
import road_routing
from schemas import RoutePoint


def test_offset_coordinate_and_loop_waypoints():
    lat, lon = 10.8700, 106.8030
    north_lat, north_lon = road_routing.offset_coordinate(lat, lon, 1.0, 0.0)
    assert north_lat > lat
    assert abs(north_lon - lon) < 1e-5

    waypoints = road_routing.build_loop_waypoints(lat, lon, radius_km=1.0, base_bearing_deg=45.0, sides=4)
    assert len(waypoints) == 6
    assert waypoints[0] == waypoints[-1]


def test_downsample_points_preserves_endpoints():
    coords = [(10.8 + i * 0.0001, 106.8 + i * 0.0001) for i in range(300)]
    sampled = road_routing.downsample_points(coords, max_points=50)
    assert len(sampled) == 50
    assert sampled[0] == RoutePoint(lat=round(coords[0][0], 6), lng=round(coords[0][1], 6))
    assert sampled[-1] == RoutePoint(lat=round(coords[-1][0], 6), lng=round(coords[-1][1], 6))


def test_gps_art_routes_with_gps_uses_osrm_real_roads(client, monkeypatch):
    road_routing._route_cache.clear()
    sample_points = [
        RoutePoint(lat=10.8700 + i * 0.001, lng=106.8030 + i * 0.001)
        for i in range(8)
    ]

    async def fake_fetch(client_arg, waypoints):
        return 4250.0, sample_points

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_fetch)

    res = client.get("/gps-art/routes?lat=10.87&lon=106.803&city=Thủ Đức")
    assert res.status_code == 200
    data = res.json()
    assert len(data) == 4
    assert all(route["city"] == "Thủ Đức" for route in data)
    assert all(route["distance_km"] == 4.25 for route in data)
    assert all(len(route["points"]) == 8 for route in data)


def test_gps_art_routes_invalid_coordinates_returns_422(client):
    res = client.get("/gps-art/routes?lat=95&lon=106")
    assert res.status_code == 422


def test_gps_art_routes_when_osrm_fails_returns_empty_not_fake_polygon(client, monkeypatch):
    road_routing._route_cache.clear()

    async def fake_fail(client_arg, waypoints):
        return None

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_fail)

    res = client.get("/gps-art/routes?lat=10.87&lon=106.803")
    assert res.status_code == 200
    assert res.json() == []


def test_adaptive_rescaling_shrinks_radius_and_picks_closer_distance(client, monkeypatch):
    road_routing._route_cache.clear()
    calls_by_count: list[list[tuple[float, float]]] = []
    target_sample = [
        RoutePoint(lat=10.8700 + i * 0.0005, lng=106.8030 + i * 0.0005)
        for i in range(8)
    ]
    rescaled_sample = [
        RoutePoint(lat=10.8710 + i * 0.0004, lng=106.8040 + i * 0.0004)
        for i in range(8)
    ]

    async def fake_fetch(client_arg, waypoints):
        calls_by_count.append(waypoints)
        span_km = road_routing.compute_path_distance_km(waypoints)
        if span_km > 1.5:
            return 4900.0, target_sample
        return 2550.0, rescaled_sample

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_fetch)
    monkeypatch.setattr(
        road_routing,
        "ROUTE_PRESETS",
        ((101, "Vòng Khởi Động 2.5km", "bolt", 2.5, 0.50, 35.0, 3),),
    )

    res = client.get("/gps-art/routes?lat=10.87&lon=106.803&city=Thủ Đức")
    assert res.status_code == 200
    data = res.json()
    assert len(data) == 1
    assert len(calls_by_count) == 2
    first_span = road_routing.compute_path_distance_km(calls_by_count[0])
    second_span = road_routing.compute_path_distance_km(calls_by_count[1])
    assert second_span < first_span
    assert data[0]["distance_km"] == 2.55
    assert len(data[0]["points"]) == 8


def test_adaptive_rescaling_skips_or_keeps_original_when_rescaled_worse(monkeypatch):
    import asyncio

    preset = (101, "Test 5km", "heart", 5.0, 0.52, 90.0, 4)
    orig_pts = [RoutePoint(lat=10.87 + i * 0.001, lng=106.80) for i in range(6)]
    worse_pts = [RoutePoint(lat=10.88 + i * 0.001, lng=106.81) for i in range(6)]
    calls = 0

    async def fake_fetch(client_arg, waypoints):
        nonlocal calls
        calls += 1
        return 9000.0, worse_pts

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_fetch)

    within_band = asyncio.run(
        road_routing._maybe_rescale_preset(None, 10.87, 106.80, preset, 0.0, (5200.0, orig_pts))
    )
    assert within_band == (5200.0, orig_pts)
    assert calls == 0

    kept_orig = asyncio.run(
        road_routing._maybe_rescale_preset(None, 10.87, 106.80, preset, 0.0, (7000.0, orig_pts))
    )
    assert calls == 1
    assert kept_orig == (7000.0, orig_pts)


def test_simplify_drawn_waypoints_distance_and_match_score():
    assert road_routing.compute_path_distance_km([]) == 0.0
    assert road_routing.compute_path_distance_km([(10.87, 106.80)]) == 0.0

    p0 = (10.8700, 106.8030)
    p1 = (10.87002, 106.80302)  # < 15m from p0
    p2 = (10.8750, 106.8030)
    p3 = (10.8750, 106.8080)
    simplified = road_routing.simplify_drawn_waypoints([p0, p1, p2, p3], max_waypoints=10)
    assert simplified == [p0, p2, p3]

    many = [(10.80 + i * 0.001, 106.80) for i in range(40)]
    capped = road_routing.simplify_drawn_waypoints(many, max_waypoints=12)
    assert len(capped) == 12
    assert capped[0] == many[0] and capped[-1] == many[-1]

    expected_km = road_routing.haversine_km(p0[0], p0[1], p2[0], p2[1])
    assert abs(road_routing.compute_path_distance_km([p0, p2]) - expected_km) < 1e-6

    assert road_routing.compute_match_score(2.0, 3.5, snapped=False) == 100
    assert road_routing.compute_match_score(0.0, 2.0, snapped=True) == 0
    assert road_routing.compute_match_score(2.0, 0.0, snapped=True) == 0
    assert road_routing.compute_match_score(4.0, 5.0, snapped=True) == 80


def test_match_drawing_snap_to_road_success(client, monkeypatch):
    snapped_pts = [
        RoutePoint(lat=10.8701, lng=106.8031),
        RoutePoint(lat=10.8712, lng=106.8042),
        RoutePoint(lat=10.8723, lng=106.8053),
    ]

    async def fake_osrm(client_arg, waypoints):
        assert len(waypoints) >= 2
        return 1850.0, snapped_pts

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", fake_osrm)
    raw_pts = [
        {"lat": 10.8700, "lng": 106.8030},
        {"lat": 10.8760, "lng": 106.8090},
        {"lat": 10.8820, "lng": 106.8140},
    ]
    res = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": True, "name": "Trái tim Thủ Đức", "city": "Thủ Đức"},
    )
    assert res.status_code == 200
    body = res.json()
    assert body["snapped"] is True
    assert body["closed_loop"] is False
    assert body["reason"] is None
    assert body["name"] == "Trái tim Thủ Đức"
    assert body["city"] == "Thủ Đức"
    assert body["distance_km"] == 1.85
    assert 0 <= body["match_score"] <= 100
    assert len(body["points"]) == 3
    assert body["points"][0] == {"lat": 10.8701, "lng": 106.8031}


def test_match_drawing_freehand_mode_uses_haversine(client, monkeypatch):
    async def should_not_call(*args, **kwargs):
        raise AssertionError("OSRM should not be called when snap_to_road is False")

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", should_not_call)
    raw_pts = [
        {"lat": 10.8700, "lng": 106.8030},
        {"lat": 10.8790, "lng": 106.8030},
    ]
    expected_km = round(
        road_routing.compute_path_distance_km([(10.8700, 106.8030), (10.8790, 106.8030)]), 2
    )
    res = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": False},
    )
    assert res.status_code == 200
    body = res.json()
    assert body["snapped"] is False
    assert body["match_score"] == 100
    assert body["distance_km"] == expected_km
    assert body["points"] == raw_pts


def test_match_drawing_osrm_failure_rejects_with_reason(client, monkeypatch):
    async def fake_osrm_none(client_arg, waypoints):
        return None

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", fake_osrm_none)
    raw_pts = [
        {"lat": 10.8700, "lng": 106.8030},
        {"lat": 10.8740, "lng": 106.8060},
        {"lat": 10.8780, "lng": 106.8090},
    ]
    res = client.post(
        "/gps-art/match-drawing",
        json={"points": raw_pts, "snap_to_road": True, "city": "Quận 1"},
    )
    assert res.status_code == 200
    body = res.json()
    assert body["snapped"] is False
    assert body["match_score"] == 0
    assert body["distance_km"] == 0.0
    assert body["points"] == []
    assert isinstance(body["reason"], str) and len(body["reason"]) > 0
    assert body["city"] == "Quận 1"


def test_match_drawing_invalid_input_returns_422(client):
    one_point = client.post(
        "/gps-art/match-drawing",
        json={"points": [{"lat": 10.87, "lng": 106.80}], "snap_to_road": True},
    )
    assert one_point.status_code == 422

    empty_points = client.post(
        "/gps-art/match-drawing",
        json={"points": [], "snap_to_road": False},
    )
    assert empty_points.status_code == 422

    bad_coord = client.post(
        "/gps-art/match-drawing",
        json={"points": [{"lat": 99.0, "lng": 106.80}, {"lat": 10.87, "lng": 106.80}]},
    )
    assert bad_coord.status_code == 422


def test_simplify_douglas_peucker_keeps_corners_and_max_waypoints():
    p0 = (10.8700, 106.8030)
    collinear = (10.8715, 106.8030)
    corner = (10.8730, 106.8030)
    end = (10.8730, 106.8060)
    simplified = drawing_snap.simplify_douglas_peucker([p0, collinear, corner, end], epsilon_km=0.025)
    assert simplified == [p0, corner, end]

    zigzag = [(10.8700 + i * 0.0005, 106.8030 + (0.001 if i % 2 else 0.0)) for i in range(30)]
    capped = drawing_snap.simplify_douglas_peucker(zigzag, epsilon_km=0.005, max_waypoints=10)
    assert len(capped) == 10
    assert capped[0] == zigzag[0] and capped[-1] == zigzag[-1]


def test_auto_close_loop_boundaries():
    loop_pts = [
        (10.8700, 106.8030),
        (10.8720, 106.8030),
        (10.8720, 106.8050),
        (10.8700, 106.8050),
        (10.8704, 106.8032),  # ~49m from start, perimeter > 0.6 km
    ]
    assert drawing_snap.should_auto_close_loop(loop_pts) is True
    closed, is_closed = drawing_snap.apply_auto_close(loop_pts)
    assert is_closed is True
    assert closed[-1] == loop_pts[0] and len(closed) == len(loop_pts) + 1

    too_short = [(10.8700, 106.8030), (10.8702, 106.8030), (10.8702, 106.8032), (10.8700, 106.8032)]
    assert drawing_snap.should_auto_close_loop(too_short) is False
    kept_short, flag_short = drawing_snap.apply_auto_close(too_short)
    assert flag_short is False and kept_short == too_short

    gap_too_wide = [
        (10.8700, 106.8030),
        (10.8720, 106.8030),
        (10.8720, 106.8050),
        (10.8720, 106.8060),  # > 120m from start
    ]
    assert drawing_snap.should_auto_close_loop(gap_too_wide) is False


def test_is_within_road_proximity_thresholds():
    assert drawing_snap.is_within_road_proximity([]) is False
    assert drawing_snap.is_within_road_proximity([10.0, 65.1]) is False
    assert drawing_snap.is_within_road_proximity([40.0, 40.0]) is False
    assert drawing_snap.is_within_road_proximity([35.0, 35.0]) is True
    assert drawing_snap.is_within_road_proximity([65.0, 20.0, 20.0]) is True


def test_match_drawing_nearly_closed_loop_sets_closed_loop_true(client, monkeypatch):
    snapped_loop = [
        RoutePoint(lat=10.8700, lng=106.8030),
        RoutePoint(lat=10.8720, lng=106.8030),
        RoutePoint(lat=10.8720, lng=106.8050),
        RoutePoint(lat=10.8700, lng=106.8030),
    ]

    async def fake_osrm_loop(client_arg, waypoints):
        assert waypoints[0] == waypoints[-1]
        return 920.0, snapped_loop

    monkeypatch.setattr(drawing_snap, "fetch_osrm_snapped_route", fake_osrm_loop)
    raw_pts = [
        {"lat": 10.8700, "lng": 106.8030},
        {"lat": 10.8720, "lng": 106.8030},
        {"lat": 10.8720, "lng": 106.8050},
        {"lat": 10.8700, "lng": 106.8050},
        {"lat": 10.8703, "lng": 106.8032},
    ]
    res = client.post("/gps-art/match-drawing", json={"points": raw_pts, "snap_to_road": True})
    assert res.status_code == 200
    body = res.json()
    assert body["snapped"] is True
    assert body["closed_loop"] is True
    assert body["distance_km"] == 0.92
    assert body["reason"] is None


def test_offset_loop_waypoints_stays_on_one_side_and_closes_loop():
    lat, lon = 10.8707, 106.8021
    east_loop = road_routing.build_offset_loop_waypoints(lat, lon, span_km=0.8, heading_deg=90.0)
    assert len(east_loop) == 5
    assert east_loop[0] == east_loop[-1] == (lat, lon)
    assert all(pt[1] > lon for pt in east_loop[1:-1])

    west_loop = road_routing.build_offset_loop_waypoints(lat, lon, span_km=0.8, heading_deg=270.0)
    assert all(pt[1] < lon for pt in west_loop[1:-1])


def test_route_presets_and_target_names_use_km_unit():
    import re

    assert len(road_routing.ROUTE_PRESETS) == 4
    for _, name, _, _, _, _, _ in road_routing.ROUTE_PRESETS:
        assert re.search(r"\d+(?:\.\d+)?km\b", name), f"Expected 'km' unit in preset name: {name}"
        assert not re.search(r"\d+(?:\.\d+)?K\b", name), f"Unexpected 'K' unit in preset name: {name}"
