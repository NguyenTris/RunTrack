import math
from typing import Optional

import httpx

from road_routing import compute_match_score, compute_path_distance_km, downsample_points, haversine_km
from schemas import RoutePoint

AUTO_CLOSE_DISTANCE_KM = 0.12
MIN_LOOP_LENGTH_KM = 0.20
MAX_AVG_WAYPOINT_DIST_M = 120.0
MAX_SINGLE_WAYPOINT_DIST_M = 250.0
OSRM_MATCH_BASE_URL = "https://router.project-osrm.org/match/v1/foot"
OSRM_ROUTE_BASE_URL = "https://router.project-osrm.org/route/v1/foot"

_MAX_TRACEPOINT_DIST_M = 150.0
_MIN_SNAPPED_DISTANCE_M = 30.0
_REJECT_REASON = (
    "Không tìm thấy đường đi bộ gần nét vẽ "
    "(hãy vẽ gần đường phố hơn hoặc tắt Snap-to-Road)"
)


def _point_segment_distance_km(
    point: tuple[float, float], start: tuple[float, float], end: tuple[float, float]
) -> float:
    """Tính khoảng cách từ điểm đến đoạn thẳng (km) bằng phép chiếu phẳng cục bộ."""
    if start == end:
        return haversine_km(point[0], point[1], start[0], start[1])
    cos_lat = max(0.2, math.cos(math.radians((start[0] + end[0]) / 2.0)))
    km_lat, km_lon = 111.32, 111.32 * cos_lat
    sx, sy = start[1] * km_lon, start[0] * km_lat
    ex, ey = end[1] * km_lon, end[0] * km_lat
    px, py = point[1] * km_lon, point[0] * km_lat
    dx, dy = ex - sx, ey - sy
    seg_len_sq = dx * dx + dy * dy
    if seg_len_sq <= 1e-12:
        return math.hypot(px - sx, py - sy)
    t = max(0.0, min(1.0, ((px - sx) * dx + (py - sy) * dy) / seg_len_sq))
    return math.hypot(px - (sx + t * dx), py - (sy + t * dy))


def _dp_reduce(coords: list[tuple[float, float]], epsilon_km: float) -> list[tuple[float, float]]:
    if len(coords) <= 2:
        return list(coords)
    start, end = coords[0], coords[-1]
    max_dist, split_idx = -1.0, 0
    for idx in range(1, len(coords) - 1):
        dist = _point_segment_distance_km(coords[idx], start, end)
        if dist > max_dist:
            max_dist, split_idx = dist, idx
    if max_dist > epsilon_km:
        left = _dp_reduce(coords[: split_idx + 1], epsilon_km)
        right = _dp_reduce(coords[split_idx:], epsilon_km)
        return left[:-1] + right
    return [start, end]


def _sample_even_waypoints(
    coords: list[tuple[float, float]], max_waypoints: int
) -> list[tuple[float, float]]:
    if max_waypoints < 2 or len(coords) <= max_waypoints:
        return coords
    step = (len(coords) - 1) / float(max_waypoints - 1)
    sampled = [coords[int(round(i * step))] for i in range(max_waypoints - 1)]
    sampled.append(coords[-1])
    return sampled


def simplify_douglas_peucker(
    coords: list[tuple[float, float]], epsilon_km: float = 0.025, max_waypoints: int = 18
) -> list[tuple[float, float]]:
    """Rút gọn nét vẽ bằng Douglas-Peucker, giữ điểm đầu/cuối và các điểm ngoặt chính."""
    if len(coords) <= 2:
        return list(coords)
    reduced = _dp_reduce(coords, max(0.0, epsilon_km))
    return _sample_even_waypoints(reduced, max_waypoints)


def should_auto_close_loop(coords: list[tuple[float, float]]) -> bool:
    """Kiểm tra nét vẽ đủ dài và đầu/cuối đủ gần nhau để tự động khép vòng."""
    if len(coords) < 4 or compute_path_distance_km(coords) < MIN_LOOP_LENGTH_KM:
        return False
    gap_km = haversine_km(coords[0][0], coords[0][1], coords[-1][0], coords[-1][1])
    return gap_km <= AUTO_CLOSE_DISTANCE_KM


def apply_auto_close(coords: list[tuple[float, float]]) -> tuple[list[tuple[float, float]], bool]:
    """Tự động nối điểm đầu vào cuối nếu nét vẽ đủ điều kiện khép vòng."""
    if should_auto_close_loop(coords):
        return list(coords) + [coords[0]], True
    return list(coords), False


def is_within_road_proximity(waypoint_distances_m: list[float]) -> bool:
    """Xác thực các điểm neo nằm trong ngưỡng khoảng cách tới mạng lưới đường phố."""
    if not waypoint_distances_m or max(waypoint_distances_m) > MAX_SINGLE_WAYPOINT_DIST_M:
        return False
    return (sum(waypoint_distances_m) / float(len(waypoint_distances_m))) <= MAX_AVG_WAYPOINT_DIST_M


def _extract_matched_tracepoints(
    payload: dict, is_closed: bool
) -> Optional[list[tuple[float, float]]]:
    if payload.get("code") != "Ok":
        return None
    snapped: list[tuple[float, float]] = []
    for tp in payload.get("tracepoints") or []:
        if tp is None or float(tp.get("distance", 999.0)) > _MAX_TRACEPOINT_DIST_M:
            continue
        loc = tp.get("location") or []
        if len(loc) >= 2:
            snapped.append((round(float(loc[1]), 6), round(float(loc[0]), 6)))
    if len(snapped) < 2:
        return None
    if is_closed and snapped[-1] != snapped[0]:
        snapped.append(snapped[0])
    return snapped if len(set(snapped)) >= 2 else None


async def _match_trace_waypoints(
    client: httpx.AsyncClient, waypoints: list[tuple[float, float]]
) -> list[tuple[float, float]]:
    if len(waypoints) < 3:
        return waypoints
    coord_str = ";".join(f"{lon},{lat}" for lat, lon in waypoints)
    url = f"{OSRM_MATCH_BASE_URL}/{coord_str}"
    params = {"overview": "full", "geometries": "geojson", "tidy": "true", "gaps": "ignore"}
    try:
        res = await client.get(url, params=params)
        if res.status_code != 200:
            return waypoints
        matched = _extract_matched_tracepoints(res.json(), waypoints[0] == waypoints[-1])
        return matched if matched is not None else waypoints
    except Exception:
        return waypoints


def _parse_route_response(payload: dict) -> Optional[tuple[float, list[RoutePoint]]]:
    if payload.get("code") != "Ok":
        return None
    routes = payload.get("routes") or []
    if not routes:
        return None
    wp_dists = [float(wp.get("distance", 0.0)) for wp in (payload.get("waypoints") or [])]
    if not is_within_road_proximity(wp_dists):
        return None
    first = routes[0]
    distance_m = float(first.get("distance") or 0.0)
    raw_coords = (first.get("geometry") or {}).get("coordinates") or []
    if distance_m < _MIN_SNAPPED_DISTANCE_M or len(raw_coords) < 2:
        return None
    lat_lon = [(float(pt[1]), float(pt[0])) for pt in raw_coords if len(pt) >= 2]
    return (distance_m, downsample_points(lat_lon)) if len(lat_lon) >= 2 else None


async def fetch_osrm_snapped_route(
    client: httpx.AsyncClient, waypoints: list[tuple[float, float]]
) -> Optional[tuple[float, list[RoutePoint]]]:
    """Bám nét vẽ vào đường đi bộ OSRM qua /match rồi dựng tuyến liên tục bằng /route."""
    if len(waypoints) < 2:
        return None
    route_waypoints = await _match_trace_waypoints(client, waypoints)
    coord_str = ";".join(f"{lon},{lat}" for lat, lon in route_waypoints)
    url = f"{OSRM_ROUTE_BASE_URL}/{coord_str}"
    params = {"overview": "full", "geometries": "geojson", "continue_straight": "true"}
    try:
        res = await client.get(url, params=params)
        return _parse_route_response(res.json()) if res.status_code == 200 else None
    except Exception:
        return None


def _build_draw_response(
    route_name: str,
    area_name: str,
    distance_km: float,
    snapped: bool,
    match_score: int,
    closed_loop: bool,
    points: list[RoutePoint],
    reason: Optional[str] = None,
) -> dict:
    return {
        "id": 9001,
        "name": route_name,
        "distance_km": distance_km,
        "city": area_name,
        "icon_key": "pencil",
        "snapped": snapped,
        "match_score": match_score,
        "closed_loop": closed_loop,
        "reason": reason,
        "points": points,
    }


async def match_drawn_route(
    points: list[RoutePoint],
    snap_to_road: bool = True,
    name: Optional[str] = None,
    city_label: Optional[str] = None,
) -> dict:
    """Khớp nét vẽ tay lên mạng lưới đường phố OSRM hoặc trả về tuyến vẽ tự do."""
    cleaned = [(round(pt.lat, 6), round(pt.lng, 6)) for pt in points]
    closed_coords, closed_loop = apply_auto_close(cleaned)
    route_name = (name or "").strip() or "Tuyến vẽ tay của bạn"
    area_name = (city_label or "").strip() or "Gần vị trí của bạn"
    raw_km = compute_path_distance_km(closed_coords)

    if not snap_to_road:
        raw_pts = [RoutePoint(lat=la, lng=lo) for la, lo in closed_coords]
        return _build_draw_response(
            route_name, area_name, round(raw_km, 2), False, 100, closed_loop, raw_pts
        )

    waypoints = simplify_douglas_peucker(closed_coords)
    if closed_loop and waypoints and waypoints[-1] != waypoints[0]:
        waypoints.append(waypoints[0])

    routed = None
    if len(waypoints) >= 2:
        headers = {"User-Agent": "RunTrackBackend/1.0"}
        async with httpx.AsyncClient(timeout=8.0, headers=headers) as client:
            routed = await fetch_osrm_snapped_route(client, waypoints)

    if routed is None:
        return _build_draw_response(
            route_name, area_name, 0.0, False, 0, closed_loop, [], _REJECT_REASON
        )

    dist_m, snapped_points = routed
    actual_km = dist_m / 1000.0
    score = compute_match_score(raw_km, actual_km, True)
    return _build_draw_response(
        route_name, area_name, round(actual_km, 2), True, score, closed_loop, snapped_points
    )
