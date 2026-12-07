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
