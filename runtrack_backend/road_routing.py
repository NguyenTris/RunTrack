import asyncio
import math
import time
from typing import Optional

import httpx

from route_optimizer import (
    haversine_m,
    preserve_road_geometry,
    prune_redundant_segments,
    rank_loop_candidate,
    select_best_osrm_route,
)
from schemas import GpsArtRouteItem, RoutePoint

OSRM_FOOT_BASE_URL = "https://router.project-osrm.org/route/v1/foot"
ROUTE_CACHE_TTL_SECONDS = 600.0
MAX_CACHE_ENTRIES = 128

# (id, name, icon_key, target_km, radius_km, base_bearing_deg, sides)
ROUTE_PRESETS = (
    (101, "Vòng Khởi Động 2.5km", "bolt", 2.5, 0.28, 35.0, 3),
    (102, "Vòng Chạy Chuẩn 5km", "heart", 5.0, 0.52, 145.0, 4),
    (103, "Vòng Sức Bền 8km", "dinosaur", 8.0, 0.85, 250.0, 4),
    (104, "Vòng Khám Phá 3.5km", "star", 3.5, 0.38, 310.0, 3),
)

_route_cache: dict[
    tuple[float, float, str, str, Optional[float]], tuple[float, list[GpsArtRouteItem]]
] = {}


def offset_coordinate(
    lat: float, lon: float, distance_km: float, bearing_deg: float
) -> tuple[float, float]:
    """Tính tọa độ mới theo khoảng cách km và góc phương vị (độ)."""
    rad = math.radians(bearing_deg)
    d_lat = (distance_km * math.cos(rad)) / 111.32
    cos_lat = max(0.2, math.cos(math.radians(lat)))
    d_lon = (distance_km * math.sin(rad)) / (111.32 * cos_lat)
    new_lat = max(-89.9, min(89.9, lat + d_lat))
    new_lon = ((lon + d_lon + 180.0) % 360.0) - 180.0
    return round(new_lat, 6), round(new_lon, 6)


def build_offset_loop_waypoints(
    lat: float, lon: float, span_km: float, heading_deg: float
) -> list[tuple[float, float]]:
    """Sinh vòng lệch tâm về 1 phía để tránh băng qua xa lộ, sông hoặc rào chắn."""
    start = (round(lat, 6), round(lon, 6))
    p1 = offset_coordinate(lat, lon, span_km * 0.72, (heading_deg - 32.0) % 360.0)
    p2 = offset_coordinate(lat, lon, span_km * 1.15, heading_deg % 360.0)
    p3 = offset_coordinate(lat, lon, span_km * 0.72, (heading_deg + 32.0) % 360.0)
    return [start, p1, p2, p3, start]


def build_loop_waypoints(
    lat: float, lon: float, radius_km: float, base_bearing_deg: float, sides: int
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


def downsample_points(coords: list[tuple[float, float]], max_points: int = 180) -> list[RoutePoint]:
    """Giữ điểm đầu/cuối và giảm mật độ đều nếu chuỗi tọa độ vượt quá max_points."""
    if not coords:
        return []
    if len(coords) <= max_points:
        return [RoutePoint(lat=round(la, 6), lng=round(lo, 6)) for la, lo in coords]
    step = (len(coords) - 1) / float(max_points - 1)
    sampled = [coords[int(round(i * step))] for i in range(max_points - 1)]
    sampled.append(coords[-1])
    return [RoutePoint(lat=round(la, 6), lng=round(lo, 6)) for la, lo in sampled]


def haversine_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Tính khoảng cách Haversine (km) giữa hai tọa độ GPS."""
    return haversine_m(lat1, lon1, lat2, lon2) / 1000.0


def compute_path_distance_km(coords: list[tuple[float, float]]) -> float:
    """Tính tổng chiều dài đường gấp khúc (km) theo công thức Haversine."""
    if len(coords) < 2:
        return 0.0
    return sum(
        haversine_km(coords[i][0], coords[i][1], coords[i + 1][0], coords[i + 1][1])
        for i in range(len(coords) - 1)
    )


def simplify_drawn_waypoints(
    coords: list[tuple[float, float]], max_waypoints: int = 18,
) -> list[tuple[float, float]]:
    """Lọc điểm liên tiếp quá gần (< 15m, giữ điểm đầu/cuối) và lấy mẫu đều."""
    if len(coords) <= 2:
        return list(coords)
    filtered: list[tuple[float, float]] = [coords[0]]
    for pt in coords[1:-1]:
        prev = filtered[-1]
        if haversine_km(prev[0], prev[1], pt[0], pt[1]) >= 0.015:
            filtered.append(pt)
    last_pt = coords[-1]
    prev = filtered[-1]
    if len(filtered) > 1 and haversine_km(prev[0], prev[1], last_pt[0], last_pt[1]) < 0.015:
        filtered[-1] = last_pt
    else:
        filtered.append(last_pt)
    if max_waypoints < 2 or len(filtered) <= max_waypoints:
        return filtered
    step = (len(filtered) - 1) / float(max_waypoints - 1)
    sampled = [filtered[int(round(i * step))] for i in range(max_waypoints - 1)]
    sampled.append(filtered[-1])
    return sampled


def compute_match_score(raw_km: float, snapped_km: float, snapped: bool) -> int:
    """Tính điểm khớp đường (0..100); trả về 100 nếu không bám đường."""
    if not snapped:
        return 100
    if raw_km <= 0.0 or snapped_km <= 0.0:
        return 0
    ratio = min(raw_km, snapped_km) / max(raw_km, snapped_km)
    return max(0, min(100, int(round(ratio * 100.0))))


def _parse_osrm_payload(
    payload: dict, min_distance_m: float, route_mode: str = "shortest",
    direct_distance_m: float = 0.0, prune_redundant: bool = True,
) -> Optional[tuple[float, list[RoutePoint]]]:
    if payload.get("code") != "Ok":
        return None
    routes = payload.get("routes") or []
    if not routes:
        return None
    chosen = select_best_osrm_route(routes, route_mode, direct_distance_m)
    distance_m = float(chosen.get("distance") or 0.0)
    raw_coords = (chosen.get("geometry") or {}).get("coordinates") or []
    min_coords = 6 if min_distance_m >= 400.0 else 2
    if distance_m < min_distance_m or len(raw_coords) < min_coords:
        return None
    lat_lon_list = [(float(pt[1]), float(pt[0])) for pt in raw_coords if len(pt) >= 2]
    if len(lat_lon_list) < min_coords:
        return None
    if prune_redundant:
        lat_lon_list, pruned_count = prune_redundant_segments(lat_lon_list)
        if pruned_count > 0:
            distance_m = compute_path_distance_km(lat_lon_list) * 1000.0
    if distance_m < min_distance_m or len(lat_lon_list) < 2:
        return None
    return distance_m, preserve_road_geometry(lat_lon_list)


async def fetch_osrm_foot_route(
    client: httpx.AsyncClient, waypoints: list[tuple[float, float]],
    min_distance_m: float = 400.0, route_mode: str = "shortest", prune_redundant: bool = True,
) -> Optional[tuple[float, list[RoutePoint]]]:
    """Gọi OSRM Foot Routing để lấy tuyến đường đi bộ thật tối ưu bám mạng lưới đường phố."""
    if len(waypoints) < 2:
        return None
    coord_str = ";".join(f"{lon},{lat}" for lat, lon in waypoints)
    url = f"{OSRM_FOOT_BASE_URL}/{coord_str}"
    params = {
        "overview": "full", "geometries": "geojson",
        "continue_straight": "false", "alternatives": "true", "steps": "true",
    }
    direct_m = compute_path_distance_km(waypoints) * 1000.0
    try:
        res = await client.get(url, params=params)
        if res.status_code != 200:
            return None
        return _parse_osrm_payload(
            res.json(), min_distance_m, route_mode, direct_m, prune_redundant
        )
    except Exception:
        return None


async def _call_foot_route(
    client: httpx.AsyncClient, waypoints: list[tuple[float, float]],
    route_mode: str = "shortest", min_distance_m: float = 400.0,
) -> Optional[tuple[float, list[RoutePoint]]]:
    if route_mode == "shortest" and min_distance_m == 400.0:
        return await fetch_osrm_foot_route(client, waypoints)
    return await fetch_osrm_foot_route(
        client, waypoints, min_distance_m=min_distance_m, route_mode=route_mode
    )


def _is_within_target_band(actual_km: float, target_km: float) -> bool:
    return actual_km > 0.0 and target_km > 0.0 and 0.72 <= (actual_km / target_km) <= 1.30


async def _maybe_rescale_preset(
    client: httpx.AsyncClient, lat: float, lon: float,
    preset: tuple[int, str, str, float, float, float, int],
    extra_angle: float, routed: tuple[float, list[RoutePoint]], route_mode: str = "shortest",
) -> tuple[float, list[RoutePoint]]:
    _, _, _, target_km, radius_km, bearing_deg, sides = preset
    dist_m, points = routed
    actual_km = dist_m / 1000.0
    if actual_km <= 0.0 or target_km <= 0.0 or _is_within_target_band(actual_km, target_km):
        return dist_m, points
    adjusted_radius = max(0.08, min(2.0, radius_km * (target_km / actual_km)))
    adj_waypoints = build_loop_waypoints(lat, lon, adjusted_radius, bearing_deg + extra_angle, sides)
    rescaled = await _call_foot_route(client, adj_waypoints, route_mode=route_mode)
    if rescaled is not None and abs(rescaled[0] / 1000.0 - target_km) < abs(actual_km - target_km):
        return rescaled
    return dist_m, points


async def _build_single_preset(
    client: httpx.AsyncClient, lat: float, lon: float, area_name: str,
    preset: tuple[int, str, str, float, float, float, int], route_mode: str = "shortest",
) -> Optional[GpsArtRouteItem]:
    route_id, name, icon_key, target_km, radius_km, bearing_deg, sides = preset
    best: Optional[tuple[tuple[int, float, float, float], float, list[RoutePoint]]] = None
    for extra_angle in (0.0, 90.0, 180.0, 270.0):
        waypoints = build_loop_waypoints(lat, lon, radius_km, bearing_deg + extra_angle, sides)
        routed = await _call_foot_route(client, waypoints, route_mode=route_mode)
        if routed is None:
            continue
        dist_m, points = await _maybe_rescale_preset(
            client, lat, lon, preset, extra_angle, routed, route_mode=route_mode
        )
        actual_km = dist_m / 1000.0
        rank = rank_loop_candidate(lat, lon, points, actual_km, target_km)
        if best is None or rank < best[0]:
            best = (rank, dist_m, points)
        if _is_within_target_band(actual_km, target_km):
            break
    if best is None:
        return None
    return GpsArtRouteItem(
        id=route_id, name=name, distance_km=round(best[1] / 1000.0, 2),
        city=area_name, icon_key=icon_key, points=best[2],
    )


async def _refine_heading_route(
    client: httpx.AsyncClient, lat: float, lon: float, heading: float,
    span_km: float, target_km: float, route_mode: str, min_dist_m: float,
    initial: tuple[float, list[RoutePoint]],
) -> tuple[tuple[int, float, float, float], tuple[float, list[RoutePoint]]]:
    best = initial
    best_rank = rank_loop_candidate(lat, lon, initial[1], initial[0] / 1000.0, target_km)
    cur_span, cur_km = span_km, initial[0] / 1000.0
    for _ in range(3):
        if cur_km <= 0.0 or abs(cur_km - target_km) / target_km <= 0.08:
            break
        factor = max(0.35, min(2.2, target_km / cur_km))
        cur_span = max(0.08, min(12.0, cur_span * factor))
        routed = await _call_foot_route(
            client, build_offset_loop_waypoints(lat, lon, cur_span, heading),
            route_mode=route_mode, min_distance_m=min_dist_m,
        )
        if routed is None:
            break
        cur_km = routed[0] / 1000.0
        rank = rank_loop_candidate(lat, lon, routed[1], cur_km, target_km)
        if rank < best_rank:
            best_rank, best = rank, routed
    return best_rank, best


async def _build_target_distance_route(
    client: httpx.AsyncClient, lat: float, lon: float, area_name: str,
    target_distance_km: float, route_mode: str = "low_traffic",
) -> Optional[GpsArtRouteItem]:
    """Sinh tuyến gợi ý vòng lệch tâm 6 hướng, ưu tiên: (1) Đóng vòng -> (2) Ít xe -> (3) Đúng km."""
    min_dist_m = min(400.0, max(150.0, target_distance_km * 350.0))
    init_span = max(0.10, min(10.0, target_distance_km / 3.8))
    headings = (0.0, 60.0, 120.0, 180.0, 240.0, 300.0)
    probes = await asyncio.gather(*(
        _call_foot_route(client, build_offset_loop_waypoints(lat, lon, init_span, h), route_mode=route_mode, min_distance_m=min_dist_m)
        for h in headings
    ))
    scored = [
        (rank_loop_candidate(lat, lon, r[1], r[0] / 1000.0, target_distance_km), h, r)
        for h, r in zip(headings, probes) if r is not None
    ]
    if not scored:
        return None
    scored.sort(key=lambda item: item[0])
    refined = await asyncio.gather(*(
        _refine_heading_route(client, lat, lon, h, init_span, target_distance_km, route_mode, min_dist_m, r)
        for _, h, r in scored[:2]
    ))
    _, best = min(refined, key=lambda item: item[0])
    return GpsArtRouteItem(
        id=100, name=f"Lộ trình mục tiêu {target_distance_km:.1f}km",
        distance_km=round(best[0] / 1000.0, 2), city=area_name, icon_key="target", points=best[1],
    )


async def generate_real_road_routes(
    lat: float, lon: float, city_label: Optional[str] = None,
    route_mode: str = "shortest", target_distance_km: Optional[float] = None,
) -> list[GpsArtRouteItem]:
    """Sinh các tuyến vòng lặp bám đường phố thật quanh tọa độ GPS, có cache TTL 600s."""
    area_name = (city_label or "").strip() or "Gần vị trí của bạn"
    target_key = round(target_distance_km, 2) if target_distance_km is not None else None
    cache_key = (round(lat, 3), round(lon, 3), area_name, route_mode, target_key)
    now = time.monotonic()
    cached = _route_cache.get(cache_key)
    if cached and (now - cached[0]) < ROUTE_CACHE_TTL_SECONDS:
        return cached[1]

    async with httpx.AsyncClient(timeout=8.0) as client:
        tasks = [
            _build_single_preset(client, lat, lon, area_name, preset, route_mode=route_mode)
            for preset in ROUTE_PRESETS
        ]
        if target_distance_km is not None:
            tasks.insert(0, _build_target_distance_route(
                client, lat, lon, area_name, target_distance_km, route_mode=route_mode
            ))
        results = await asyncio.gather(*tasks)

    valid_routes = [route for route in results if route is not None]
    if valid_routes:
        if len(_route_cache) >= MAX_CACHE_ENTRIES:
            _route_cache.clear()
        _route_cache[cache_key] = (now, valid_routes)
    return valid_routes


async def match_drawn_route(
    points: list[RoutePoint], snap_to_road: bool = True,
    name: Optional[str] = None, city_label: Optional[str] = None,
    route_mode: str = "shortest", target_distance_km: Optional[float] = None,
    prune_redundant: bool = True,
) -> dict:
    """Khớp nét vẽ tay lên mạng lưới đường phố OSRM qua module drawing_snap."""
    from drawing_snap import match_drawn_route as _match_drawn_route

    return await _match_drawn_route(
        points, snap_to_road=snap_to_road, name=name, city_label=city_label,
        route_mode=route_mode, target_distance_km=target_distance_km,
        prune_redundant=prune_redundant,
    )
