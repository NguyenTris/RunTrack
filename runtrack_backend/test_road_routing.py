import pytest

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
        ((101, "Vòng Khởi Động 2.5K", "bolt", 2.5, 0.50, 35.0, 3),),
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

    preset = (101, "Test 5K", "heart", 5.0, 0.52, 90.0, 4)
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

    async def fake_osrm(client_arg, waypoints, min_distance_m=400.0):
        assert min_distance_m == 50.0
        assert len(waypoints) >= 2
        return 1850.0, snapped_pts

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_osrm)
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
    assert body["name"] == "Trái tim Thủ Đức"
    assert body["city"] == "Thủ Đức"
    assert body["distance_km"] == 1.85
    assert 0 <= body["match_score"] <= 100
    assert len(body["points"]) == 3
    assert body["points"][0] == {"lat": 10.8701, "lng": 106.8031}


def test_match_drawing_freehand_mode_uses_haversine(client, monkeypatch):
    async def should_not_call(*args, **kwargs):
        raise AssertionError("OSRM should not be called when snap_to_road is False")

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", should_not_call)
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


def test_match_drawing_osrm_failure_fallbacks_safely_without_losing_stroke(client, monkeypatch):
    async def fake_osrm_none(client_arg, waypoints, min_distance_m=400.0):
        return None

    monkeypatch.setattr(road_routing, "fetch_osrm_foot_route", fake_osrm_none)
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
    assert body["match_score"] == 100
    assert body["points"] == raw_pts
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
