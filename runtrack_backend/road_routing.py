import asyncio
import math
import time
from typing import Optional

import httpx

from schemas import GpsArtRouteItem, RoutePoint

OSRM_FOOT_BASE_URL = "https://router.project-osrm.org/route/v1/foot"
ROUTE_CACHE_TTL_SECONDS = 600.0
MAX_CACHE_ENTRIES = 128

# (id, name, icon_key, radius_km, base_bearing_deg, sides)
ROUTE_PRESETS = (
    (101, "Vòng Khởi Động Gần Bạn", "bolt", 0.55, 35.0, 3),
    (102, "Vòng Chạy Chuẩn 5K", "heart", 1.05, 145.0, 4),
    (103, "Vòng Sức Bền Đường Phố", "dinosaur", 1.65, 250.0, 4),
    (104, "Vòng Khám Phá Khu Vực", "star", 0.80, 310.0, 3),
)

_route_cache: dict[tuple[float, float, str], tuple[float, list[GpsArtRouteItem]]] = {}


def offset_coordinate(
    lat: float,
    lon: float,
    distance_km: float,
    bearing_deg: float,
) -> tuple[float, float]:
    """Tính tọa độ mới theo khoảng cách km và góc phương vị (độ)."""
    rad = math.radians(bearing_deg)
    d_lat = (distance_km * math.cos(rad)) / 111.32
    cos_lat = max(0.2, math.cos(math.radians(lat)))
    d_lon = (distance_km * math.sin(rad)) / (111.32 * cos_lat)
    new_lat = max(-89.9, min(89.9, lat + d_lat))
    new_lon = ((lon + d_lon + 180.0) % 360.0) - 180.0
    return round(new_lat, 6), round(new_lon, 6)


def build_loop_waypoints(
    lat: float,
    lon: float,
    radius_km: float,
    base_bearing_deg: float,
    sides: int,
) -> list[tuple[float, float]]:
    """Sinh danh sách waypoint tạo vòng lặp khép kín bắt đầu và kết thúc tại (lat, lon)."""
    side_count = max(2, sides)
    waypoints: list[tuple[float, float]] = [(round(lat, 6), round(lon, 6))]
    step_deg = 360.0 / (side_count + 1)
    for idx in range(1, side_count + 1):
        bearing = (base_bearing_deg + idx * step_deg) % 360.0
        scale = 1.0 if idx % 2 == 1 else 0.78
        waypoints.append(offset_coordinate(lat, lon, radius_km * scale, bearing))
    waypoints.append((round(lat, 6), round(lon, 6)))
    return waypoints


def downsample_points(
    coords: list[tuple[float, float]],
    max_points: int = 180,
) -> list[RoutePoint]:
    """Giữ điểm đầu/cuối và giảm mật độ đều nếu chuỗi tọa độ vượt quá max_points."""
    if not coords:
        return []
    if len(coords) <= max_points:
        return [RoutePoint(lat=round(la, 6), lng=round(lo, 6)) for la, lo in coords]
    step = (len(coords) - 1) / float(max_points - 1)
    sampled = [coords[int(round(i * step))] for i in range(max_points - 1)]
    sampled.append(coords[-1])
    return [RoutePoint(lat=round(la, 6), lng=round(lo, 6)) for la, lo in sampled]


async def fetch_osrm_foot_route(
    client: httpx.AsyncClient,
    waypoints: list[tuple[float, float]],
) -> Optional[tuple[float, list[RoutePoint]]]:
    """Gọi OSRM Foot Routing để lấy tuyến đường đi bộ thật bám theo mạng lưới đường phố."""
    if len(waypoints) < 2:
        return None
    coord_str = ";".join(f"{lon},{lat}" for lat, lon in waypoints)
    url = f"{OSRM_FOOT_BASE_URL}/{coord_str}"
    try:
        res = await client.get(url, params={"overview": "full", "geometries": "geojson"})
        if res.status_code != 200:
            return None
        payload = res.json()
        if payload.get("code") != "Ok":
            return None
        routes = payload.get("routes") or []
        if not routes:
            return None
        first = routes[0]
        distance_m = float(first.get("distance") or 0.0)
        raw_coords = (first.get("geometry") or {}).get("coordinates") or []
        if distance_m < 400.0 or len(raw_coords) < 6:
            return None
        lat_lon_list = [(float(pt[1]), float(pt[0])) for pt in raw_coords if len(pt) >= 2]
        if len(lat_lon_list) < 6:
            return None
        return distance_m, downsample_points(lat_lon_list)
    except Exception:
        return None


async def _build_single_preset(
    client: httpx.AsyncClient,
    lat: float,
    lon: float,
    area_name: str,
    preset: tuple[int, str, str, float, float, int],
) -> Optional[GpsArtRouteItem]:
    route_id, name, icon_key, radius_km, bearing_deg, sides = preset
    for extra_angle in (0.0, 90.0):
        waypoints = build_loop_waypoints(lat, lon, radius_km, bearing_deg + extra_angle, sides)
        routed = await fetch_osrm_foot_route(client, waypoints)
        if routed is not None:
            dist_m, points = routed
            return GpsArtRouteItem(
                id=route_id,
                name=name,
                distance_km=round(dist_m / 1000.0, 2),
                city=area_name,
                icon_key=icon_key,
                points=points,
            )
    return None


async def generate_real_road_routes(
    lat: float,
    lon: float,
    city_label: Optional[str] = None,
) -> list[GpsArtRouteItem]:
    """Sinh các tuyến vòng lặp bám đường phố thật quanh tọa độ GPS, có cache TTL 600s."""
    area_name = (city_label or "").strip() or "Gần vị trí của bạn"
    cache_key = (round(lat, 3), round(lon, 3), area_name)
    now = time.monotonic()
    cached = _route_cache.get(cache_key)
    if cached and (now - cached[0]) < ROUTE_CACHE_TTL_SECONDS:
        return cached[1]

    async with httpx.AsyncClient(timeout=8.0) as client:
        tasks = [
            _build_single_preset(client, lat, lon, area_name, preset)
            for preset in ROUTE_PRESETS
        ]
        results = await asyncio.gather(*tasks)

    valid_routes = [route for route in results if route is not None]
    if valid_routes:
        if len(_route_cache) >= MAX_CACHE_ENTRIES:
            _route_cache.clear()
        _route_cache[cache_key] = (now, valid_routes)
    return valid_routes
