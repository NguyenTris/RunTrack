import math
import re

from schemas import RoutePoint

_MAJOR_ROAD_WORDS = (
    "quốc lộ", "quoc lo", "cao tốc", "cao toc", "tỉnh lộ", "tinh lo",
    "đại lộ", "dai lo", "xa lộ", "xa lo", "vành đai", "vanh dai",
    "highway", "expressway", "boulevard", "national", "motorway", "trunk",
)
_MAJOR_CODE_RE = re.compile(r"\b(ql|ct|dt|đt)[\s\-]*\d*\b")

_QUIET_ROAD_WORDS = (
    "công viên", "cong vien", "phố đi bộ", "pho di bo", "bờ kè", "bo ke",
    "nội bộ", "noi bo", "hẻm", "hem", "ngõ", "ngo", "kiệt", "kiet",
    "park", "alley", "lane", "path", "trail", "footway", "walkway", "promenade",
)
_MICRO_LOOP_MAX_M = 95.0
_SPUR_MAX_LATERAL_M = 25.0
_UTURN_COS_THRESHOLD = -0.75


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Tính khoảng cách Haversine (mét) giữa hai tọa độ GPS."""
    earth_radius_m = 6371000.0
    d_lat = math.radians(lat2 - lat1)
    d_lon = math.radians(lon2 - lon1)
    half_chord = (
        math.sin(d_lat / 2.0) ** 2
        + math.cos(math.radians(lat1))
        * math.cos(math.radians(lat2))
        * (math.sin(d_lon / 2.0) ** 2)
    )
    return 2.0 * earth_radius_m * math.asin(min(1.0, math.sqrt(max(0.0, half_chord))))


def _point_segment_distance_m(
    point: tuple[float, float], start: tuple[float, float], end: tuple[float, float],
) -> float:
    """Tính khoảng cách vuông góc (mét) từ điểm đến đoạn thẳng bằng phép chiếu cục bộ."""
    if start == end:
        return haversine_m(point[0], point[1], start[0], start[1])
    cos_lat = max(0.2, math.cos(math.radians((start[0] + end[0]) / 2.0)))
    m_lat, m_lon = 111320.0, 111320.0 * cos_lat
    sx, sy = start[1] * m_lon, start[0] * m_lat
    ex, ey = end[1] * m_lon, end[0] * m_lat
    px, py = point[1] * m_lon, point[0] * m_lat
    dx, dy = ex - sx, ey - sy
    seg_len_sq = dx * dx + dy * dy
    if seg_len_sq <= 1e-12:
        return math.hypot(px - sx, py - sy)
    t = max(0.0, min(1.0, ((px - sx) * dx + (py - sy) * dy) / seg_len_sq))
    return math.hypot(px - (sx + t * dx), py - (sy + t * dy))


def douglas_peucker_m(
    coords: list[tuple[float, float]], tolerance_m: float,
) -> list[tuple[float, float]]:
    """Rút gọn chuỗi tọa độ theo Douglas-Peucker dạng lặp (tránh tràn stack)."""
    n = len(coords)
    if n <= 2 or tolerance_m <= 0.0:
        return list(coords)
    keep = [False] * n
    keep[0] = keep[n - 1] = True
    stack: list[tuple[int, int]] = [(0, n - 1)]
    while stack:
        start_idx, end_idx = stack.pop()
        max_dist, split_idx = -1.0, -1
        for idx in range(start_idx + 1, end_idx):
            dist = _point_segment_distance_m(coords[idx], coords[start_idx], coords[end_idx])
            if dist > max_dist:
                max_dist, split_idx = dist, idx
        if max_dist > tolerance_m and split_idx != -1:
            keep[split_idx] = True
            stack.extend([(start_idx, split_idx), (split_idx, end_idx)])
    return [coords[i] for i in range(n) if keep[i]]


def _cap_points_evenly(
    coords: list[tuple[float, float]], max_points: int,
) -> list[tuple[float, float]]:
    if max_points < 2 or len(coords) <= max_points:
        return coords
    step = (len(coords) - 1) / float(max_points - 1)
    sampled = [coords[int(round(i * step))] for i in range(max_points - 1)]
    sampled.append(coords[-1])
    return sampled


def preserve_road_geometry(
    coords: list[tuple[float, float]], tolerance_m: float = 1.5, max_points: int = 1200,
) -> list[RoutePoint]:
    """Giữ trọn khúc cua đường thật bằng Douglas-Peucker ngưỡng nhỏ (~1.5m)."""
    if not coords:
        return []
    if len(coords) <= 2:
        return [RoutePoint(lat=round(la, 6), lng=round(lo, 6)) for la, lo in coords]
    tol = max(0.0, tolerance_m)
    reduced = douglas_peucker_m(coords, tol)
    step_tol = max(tol, 1.0)
    for _ in range(5):
        if len(reduced) <= max_points:
            break
        step_tol *= 2.0
        reduced = douglas_peucker_m(coords, step_tol)
    if len(reduced) > max_points:
        reduced = _cap_points_evenly(reduced, max_points)
    return [RoutePoint(lat=round(la, 6), lng=round(lo, 6)) for la, lo in reduced]


def _dedupe_jitter(
    coords: list[tuple[float, float]], min_gap_m: float = 1.0,
) -> list[tuple[float, float]]:
    if len(coords) <= 2:
        return list(coords)
    cleaned: list[tuple[float, float]] = [coords[0]]
    for pt in coords[1:-1]:
        if haversine_m(cleaned[-1][0], cleaned[-1][1], pt[0], pt[1]) >= min_gap_m:
            cleaned.append(pt)
    cleaned.append(coords[-1])
    return cleaned


def _is_redundant_spur_segment(
    coords: list[tuple[float, float]], start_idx: int, end_idx: int, cum_m: float,
) -> bool:
    """Phân biệt nhánh cụt/vòng nhiễu nhỏ với vòng/cánh hình vẽ có diện tích thật."""
    if cum_m <= _MICRO_LOOP_MAX_M:
        return True
    anchor = coords[start_idx]
    interior = coords[start_idx + 1 : end_idx]
    apex = max(interior, key=lambda pt: haversine_m(anchor[0], anchor[1], pt[0], pt[1]))
    max_lateral_m = max(_point_segment_distance_m(pt, anchor, apex) for pt in interior)
    return max_lateral_m <= _SPUR_MAX_LATERAL_M


def _path_length_m(coords: list[tuple[float, float]]) -> float:
    return sum(
        haversine_m(coords[i][0], coords[i][1], coords[i + 1][0], coords[i + 1][1])
        for i in range(len(coords) - 1)
    )


def _is_sharp_uturn(
    prev_pt: tuple[float, float], curr_pt: tuple[float, float], next_pt: tuple[float, float],
) -> bool:
    """Kiểm tra góc rẽ tại curr_pt vượt 140° (cos(theta) < -0.75)."""
    cos_lat = max(0.2, math.cos(math.radians(curr_pt[0])))
    m_lat, m_lon = 111320.0, 111320.0 * cos_lat
    v1x, v1y = (curr_pt[1] - prev_pt[1]) * m_lon, (curr_pt[0] - prev_pt[0]) * m_lat
    v2x, v2y = (next_pt[1] - curr_pt[1]) * m_lon, (next_pt[0] - curr_pt[0]) * m_lat
    len1, len2 = math.hypot(v1x, v1y), math.hypot(v2x, v2y)
    if len1 <= 1e-6 or len2 <= 1e-6:
        return False
    return ((v1x * v2x + v1y * v2y) / (len1 * len2)) < _UTURN_COS_THRESHOLD


def _find_spur_end(
    coords: list[tuple[float, float]], start_idx: int,
    back_threshold_m: float, max_spur_m: float, max_cut_m: float,
) -> int:
    """Tìm chỉ số xa nhất tạo nhánh cụt/vòng xoắn nhỏ quay về gần start_idx."""
    n = len(coords)
    best_j = -1
    cum_m = 0.0
    limit_m = min(max_spur_m, max_cut_m)
    anchor = coords[start_idx]
    for j in range(start_idx + 1, n):
        cum_m += haversine_m(coords[j - 1][0], coords[j - 1][1], coords[j][0], coords[j][1])
        if cum_m >= limit_m:
            break
        if j <= start_idx + 1 or (start_idx == 0 and j >= n - 2):
            continue
        direct_m = haversine_m(anchor[0], anchor[1], coords[j][0], coords[j][1])
        if direct_m <= back_threshold_m and cum_m >= max(12.0, direct_m * 1.8):
            if _is_redundant_spur_segment(coords, start_idx, j, cum_m):
                best_j = j
    return best_j


def _prune_single_pass(
    coords: list[tuple[float, float]], back_threshold_m: float, max_spur_m: float,
) -> tuple[list[tuple[float, float]], int]:
    n = len(coords)
    if n < 4:
        return list(coords), 0
    max_cut_m = _path_length_m(coords) * 0.5
    result: list[tuple[float, float]] = []
    pruned = 0
    idx = 0
    while idx < n:
        result.append(coords[idx])
        spur_end = _find_spur_end(coords, idx, back_threshold_m, max_spur_m, max_cut_m)
        if spur_end != -1:
            pruned += 1
            p_start, p_end = coords[idx], coords[spur_end]
            gap_m = haversine_m(p_start[0], p_start[1], p_end[0], p_end[1])
            idx = spur_end + 1 if gap_m <= 3.0 else spur_end
        else:
            idx += 1
    return ([coords[0], coords[-1]], pruned) if len(result) < 2 else (result, pruned)


def _prune_uturn_spikes(
    coords: list[tuple[float, float]], max_spur_m: float,
) -> tuple[list[tuple[float, float]], int]:
    """Loại bỏ đỉnh nhọn quay đầu gấp (> 140°) giữa các đoạn liên tiếp."""
    n = len(coords)
    if n < 4:
        return list(coords), 0
    max_cut_m = min(max_spur_m, _path_length_m(coords) * 0.5)
    result: list[tuple[float, float]] = [coords[0]]
    pruned, removed_m = 0, 0.0
    for idx in range(1, n - 1):
        prev_pt, curr_pt, next_pt = result[-1], coords[idx], coords[idx + 1]
        seg_m = (
            haversine_m(prev_pt[0], prev_pt[1], curr_pt[0], curr_pt[1])
            + haversine_m(curr_pt[0], curr_pt[1], next_pt[0], next_pt[1])
        )
        if (removed_m + seg_m) < max_cut_m and _is_sharp_uturn(prev_pt, curr_pt, next_pt):
            pruned += 1
            removed_m += seg_m
            continue
        result.append(curr_pt)
    result.append(coords[-1])
    return ([coords[0], coords[-1]], pruned) if len(result) < 2 else (result, pruned)


def prune_redundant_segments(
    coords: list[tuple[float, float]], back_threshold_m: float = 28.0, max_spur_m: float = 600.0,
) -> tuple[list[tuple[float, float]], int]:
    """Phát hiện và loại bỏ nhánh cụt đi-vào-quay-ra, góc quay đầu gấp và vòng xoắn siêu nhỏ."""
    if len(coords) < 4:
        return list(coords), 0
    current = _dedupe_jitter(coords)
    total_pruned = 0
    for _ in range(8):
        current, spur_count = _prune_single_pass(current, back_threshold_m, max_spur_m)
        current, uturn_count = _prune_uturn_spikes(current, max_spur_m)
        count = spur_count + uturn_count
        total_pruned += count
        if count == 0:
            break
    return current, total_pruned


def _is_major_traffic_step(text: str) -> bool:
    if any(word in text for word in _MAJOR_ROAD_WORDS):
        return True
    return bool(_MAJOR_CODE_RE.search(text))


def _is_quiet_step(text: str, mode: str) -> bool:
    if any(word in text for word in _QUIET_ROAD_WORDS):
        return True
    return not text and mode in ("walking", "foot", "")


def _low_traffic_step_score(route_obj: dict) -> float:
    total = 0.0
    has_steps = False
    for leg in route_obj.get("legs") or []:
        for step in leg.get("steps") or []:
            has_steps = True
            step_dist = float(step.get("distance") or 0.0)
            name = str(step.get("name") or "").lower()
            ref = str(step.get("ref") or "").lower()
            mode = str(step.get("mode") or "").lower()
            combined = f"{name} {ref}".strip()
            if _is_major_traffic_step(combined):
                total += step_dist * 2.8
            elif _is_quiet_step(combined, mode):
                total += step_dist * 0.75
            else:
                total += step_dist
    return total if has_steps else float(route_obj.get("distance") or 0.0)


def score_osrm_route(
    route_obj: dict, route_mode: str, direct_distance_m: float = 0.0,
) -> float:
    """Chấm điểm phương án lộ trình OSRM (điểm càng thấp càng tốt)."""
    distance_m = float(route_obj.get("distance") or 0.0)
    if distance_m <= 0.0:
        return float("inf")
    if route_mode == "low_traffic":
        score = _low_traffic_step_score(route_obj)
        detour_limit, detour_weight = 1.50, 0.50
    else:
        score = distance_m
        detour_limit, detour_weight = 1.35, 0.25
    if direct_distance_m > 0.0:
        detour_ratio = distance_m / direct_distance_m
        if detour_ratio > detour_limit:
            score += (detour_ratio - detour_limit) * distance_m * detour_weight
    return max(1.0, score)


def select_best_osrm_route(
    routes: list[dict], route_mode: str = "shortest", direct_distance_m: float = 0.0,
) -> dict:
    """Chọn phương án tốt nhất trong danh sách routes trả về từ OSRM."""
    if not routes:
        raise ValueError("Danh sách routes OSRM không được rỗng")
    return min(routes, key=lambda r: score_osrm_route(r, route_mode, direct_distance_m))


def scale_shape_coords(
    coords: list[tuple[float, float]], scale_factor: float,
) -> list[tuple[float, float]]:
    """Co giãn hình vẽ quanh tâm hình học (centroid), giữ nguyên tỷ lệ hình dáng."""
    if len(coords) < 2 or scale_factor <= 0.0:
        return list(coords)
    is_closed = coords[0] == coords[-1] and len(coords) > 2
    base = coords[:-1] if is_closed else coords
    center_lat = sum(pt[0] for pt in base) / float(len(base))
    center_lon = sum(pt[1] for pt in base) / float(len(base))
    scaled: list[tuple[float, float]] = []
    for lat, lon in base:
        new_lat = max(-89.9, min(89.9, center_lat + (lat - center_lat) * scale_factor))
        new_lon = ((center_lon + (lon - center_lon) * scale_factor + 180.0) % 360.0) - 180.0
        scaled.append((round(new_lat, 6), round(new_lon, 6)))
    if is_closed:
        scaled.append(scaled[0])
    return scaled


def rank_loop_candidate(
    start_lat: float, start_lon: float, points: list[RoutePoint],
    actual_km: float, target_km: float, traffic_ratio: float = 1.0,
) -> tuple[int, float, float, float]:
    """Xếp hạng tuyến gợi ý: (1) Đóng vòng & chống phình cự ly -> (2) Giao thông -> (3) Độ dài."""
    if not points:
        return (9999, float("inf"), float("inf"), float("inf"))
    end_pt = points[-1]
    closure_m = haversine_m(start_lat, start_lon, end_pt.lat, end_pt.lng)
    closure_tier = 0 if closure_m <= 50.0 else int(closure_m // 25.0) + 1
    rel_err = abs(actual_km - target_km) / max(0.1, target_km)
    bloat_tier = 0 if rel_err <= 0.45 else int((rel_err - 0.45) / 0.15) + 2
    closure_tie = 0.0 if closure_tier == 0 else round(closure_m, 1)
    traffic_bucket = round(max(0.5, traffic_ratio), 2)
    dist_penalty = 1.0 + max(0.0, rel_err - 0.35) * 3.0
    dist_error = round(abs(actual_km - target_km) * dist_penalty, 3)
    return (closure_tier + bloat_tier, closure_tie, traffic_bucket, dist_error)
