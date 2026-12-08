# FEATURE_MAP.md — Bản Đồ Tính Năng & Hợp Đồng API (RunTrack)

Tài liệu này là nguồn sự thật duy nhất (Contract-First) cho đội ngũ phát triển (`coordinator`, `backend-dev`, `ui-ux-dev`, `tester`).

## 1. Bất Biến Nghiệp Vụ (Business Invariants)
- **Phân quyền (RBAC):** Mọi tài khoản có `role` thuộc `{"user", "admin"}` (mặc định `"user"`). Toàn bộ endpoint `/admin/*` yêu cầu JWT hợp lệ (401 nếu thiếu/hết hạn/thu hồi) và `role == "admin"` (403 nếu là `"user"`).
- **An toàn xóa & phân quyền Admin:** Admin không được tự xóa (`DELETE /admin/users/{self_id}` trả `400`), không được tự hạ quyền (`PUT /admin/users/{self_id}` với `role != "admin"` trả `400`), và không được xóa chính mình qua bulk delete. Khi xóa User hoặc Club, hệ thống dọn sạch toàn bộ bản ghi liên quan.
- **Tương thích ngược DB VPS:** Khi Backend khởi động (`lifespan`), tự động kiểm tra và bổ sung cột `users.role` nếu DB cũ chưa có; tạo bảng `clubs` và `club_members` an toàn.
- **Thu hồi phiên:** `POST /auth/logout` đưa JWT vào `token_blacklist`; Android luôn xóa token local dù mạng lỗi.
- **Buổi chạy hợp lệ & Đồng bộ Offline:** `POST /activities` chấp nhận `distance_km >= 0` (`duration_seconds > 0`, bảo vệ chia cho 0 khi tính `avg_pace_seconds`). Phía Android gửi tối thiểu `0.01 km` để tương thích ngược VPS cũ (`exclusiveMinimum: 0.0`), đồng thời lưu thật vào `LocalActivityStore` khi mất mạng/lỗi server và tự đồng bộ + gộp hiển thị trên Dashboard (`HomeFragment`), Hồ sơ (`ProfileFragment`) và Lịch sử (`ActivityHistoryActivity`).
- **CLB dữ liệu thật:** `GET /search/clubs` và `POST /clubs/{club_id}/toggle-join` đọc/ghi trực tiếp bảng `clubs` & `club_members`, không dùng danh sách hardcode.
- **Chuẩn hóa đơn vị khoảng cách tuyến đường (`km`):** Mọi tên tuyến gợi ý/mục tiêu (Backend & Android) sử dụng hậu tố `km` (ví dụ `2.5km`, `3.5km`, `5km`, `8km`, `5.0km`) thay vì `K` đơn lẻ; badge tag dùng `5KM ROAD`.
- **Loại bỏ đường thừa trên tuyến GPS Art:** Bộ cắt tỉa `prune_redundant_segments` / `pruneRedundantSegments` hỗ trợ cắt nhánh cụt/đi-vào-quay-ra dài tới `600m` (`back_threshold <= 28m`, `max_lateral <= 25m`), phát hiện quay đầu gấp (U-turn > 140°), lặp tối đa 8 lượt tới khi hội tụ và phạt nặng ứng viên lệch cự ly lớn.
- **Hiển thị bản đồ sau khi chạy:** `TrackingActivity` luôn ghi nhận điểm xuất phát đầu tiên (không bị Auto-Pause chặn) và fallback `lastRealLocation ?: latestNavigationLocation` khi dừng; `RunSummaryActivity` hiển thị Google Map kèm marker vị trí xuất phát ngay cả khi `route_points.size == 1` (chỉ ẩn map khi là máy chạy bộ hoặc `route_points` rỗng).
- **Lọc GPS chống tuyến đường chạy ảo:** `GpsTrackFilter` chỉ ghi nhận `GPS_PROVIDER` vào chuỗi track (không trộn `NETWORK_PROVIDER`), siết `accuracy <= 20m` (`15m` ở `HIGH_PRECISION_ART`), dùng ngưỡng dịch chuyển động `max(3.0m, accuracy * 0.65)`, và chặn nhảy cóc (`speed > 11.5 m/s` hoặc nhảy `> 35m` trong `<= 3s`).

## 2. Hợp Đồng API (API Contract)

### 2.1. Auth & User
| Method | Endpoint | Auth | Request / Query | Response |
| :--- | :--- | :---: | :--- | :--- |
| `POST` | `/auth/register` | Public | `{email, password, full_name}` | `200 {message, user}` |
| `POST` | `/auth/login` | Public | `{email, password}` | `200 {access_token, token_type}` |
| `POST` | `/auth/logout` | Bearer | — | `200 {message}` |
| `PUT` | `/auth/change-password` | Bearer | `{old_password, new_password}` | `200 {message}` / `400` |
| `GET` | `/user/profile` | Bearer | — | `200 UserProfileResponse` |
| `PUT` | `/user/profile` | Bearer | `{full_name?, height?, weight?, weekly_goal_km?}` | `200 UserProfileResponse` |

### 2.2. Dashboard, Activities & Search
| Method | Endpoint | Auth | Request / Query | Response |
| :--- | :--- | :---: | :--- | :--- |
| `GET` | `/dashboard/home-stats` | Bearer | — | `200 {total_distance_km, weekly_goal_km, completion_percentage, active_days: int[]}` |
| `GET` | `/dashboard/recent-activities` | Bearer | `?limit=5` | `200 ActivityItem[]` |
| `POST` | `/activities` | Bearer | `{title, distance_km, duration_seconds, avg_pace_seconds?, calories_burned?, start_time?}` | `201 ActivityItem` |
| `GET` | `/activities/weekly` | Bearer | — | `200 WeeklyActivitiesResponse` |
| `GET` | `/search/friends` | Bearer | `?q=&page=1&limit=10` | `200 FriendResponse[]` |
| `GET` | `/search/clubs` | Bearer | `?q=&page=1&limit=10` | `200 ClubResponse[]` |
| `POST` | `/clubs/{club_id}/toggle-join` | Bearer | — | `200 ClubResponse` / `404` |

### 2.3. Admin Stats & CRUD (Tất cả yêu cầu `role == "admin"`)
| Method | Endpoint | Request / Query | Response |
| :--- | :--- | :--- | :--- |
| `GET` | `/admin/stats` | `?days=7\|30\|90&from_date=YYYY-MM-DD&to_date=YYYY-MM-DD` | `200 AdminStatsResponse` (gồm chỉ số toàn hệ thống, `period_start`, `period_end`, `period_metrics`, `previous_period_metrics`, `growth_pct`, `daily_stats[]`, `top_runners[]`) |
| `GET` | `/admin/users` | `?q=&role=&sort_by=id\|full_name\|created_at\|activities_count\|total_distance_km&order=asc\|desc&page=1&limit=20` | `200 {items: AdminUserItem[], total, page, limit, total_pages}` |
| `POST` | `/admin/users` | `{email, password, full_name, role="user", height_cm?, weight_kg?, weekly_goal_km=40.0}` | `201 AdminUserItem` |
| `PUT` | `/admin/users/{user_id}` | `{full_name?, role?, height_cm?, weight_kg?, weekly_goal_km?, new_password?}` | `200 AdminUserItem` / `400` (chặn tự hạ quyền) |
| `DELETE` | `/admin/users/{user_id}` | — | `200 {message}` / `400` / `404` |
| `POST` | `/admin/users/bulk-delete` | `{ids: int[]}` | `200 {deleted_count, skipped_ids[], message}` / `400` |
| `GET` | `/admin/activities` | `?q=&user_id=&from_date=&to_date=&min_distance_km=&max_distance_km=&sort_by=start_time\|distance_km\|duration_seconds\|avg_pace_seconds\|calories_burned&order=asc\|desc&page=1&limit=20` | `200 {items: AdminActivityItem[], total, page, limit, total_pages}` |
| `POST` | `/admin/activities` | `{user_id, title, activity_type?, distance_km, duration_seconds, avg_pace_seconds?, calories_burned?, avg_heart_rate?, start_time?}` | `201 AdminActivityItem` |
| `PUT` | `/admin/activities/{activity_id}` | `{title?, activity_type?, distance_km?, duration_seconds?, avg_pace_seconds?, calories_burned?, avg_heart_rate?, start_time?}` (tự tính lại pace nếu sửa km/thời lượng) | `200 AdminActivityItem` |
| `DELETE` | `/admin/activities/{activity_id}` | — | `200 {message}` / `404` |
| `POST` | `/admin/activities/bulk-delete` | `{ids: str[]}` | `200 {deleted_count, skipped_ids[], message}` |
| `GET` | `/admin/clubs` | `?q=&sort_by=id\|name\|member_count\|created_at&order=asc\|desc&page=1&limit=20` | `200 {items: AdminClubItem[], total, page, limit, total_pages}` |
| `POST` | `/admin/clubs` | `{name, description=""}` | `201 AdminClubItem` |
| `PUT` | `/admin/clubs/{club_id}` | `{name?, description?}` | `200 AdminClubItem` |
| `DELETE` | `/admin/clubs/{club_id}` | — | `200 {message}` / `404` |
| `POST` | `/admin/clubs/bulk-delete` | `{ids: int[]}` | `200 {deleted_count, skipped_ids[], message}` |
| `GET` | `/admin/clubs/{club_id}/members` | — | `200 AdminClubMemberItem[]` |
| `POST` | `/admin/clubs/{club_id}/members` | `{user_id, role="member"}` | `201 AdminClubMemberItem` |
| `DELETE` | `/admin/clubs/{club_id}/members/{user_id}` | — | `200 {message}` / `404` |

## 3. Tài Khoản Seed Mặc Định (`runtrack_backend/seed.py`)
- **Admin:** `admin@runtrack.app` / `Admin@123`
- **Runners:** `runner1@runtrack.app`, `runner2@runtrack.app`, `runner3@runtrack.app` / `Runner@123`

## 4. Hợp Đồng API Cốt Lõi Mở Rộng (Core Features Complete)

### 4.1. Auth Quên mật khẩu OTP
| Method | Endpoint | Auth | Request | Response |
| :--- | :--- | :---: | :--- | :--- |
| `POST` | `/auth/forgot-password` | Public | `{email}` | `200 {message, demo_otp?}` (OTP 6 số, hạn 10 phút, trả `demo_otp` khi `DEMO_MODE=true`) |
| `POST` | `/auth/reset-password` | Public | `{email, otp, new_password}` | `200 {message}` / `400` |

### 4.2. Tiến Độ Tháng & Bảng Xếp Hạng (`progress_routes.py`)
| Method | Endpoint | Auth | Query | Response |
| :--- | :--- | :---: | :--- | :--- |
| `GET` | `/progress/month` | Bearer | `?year=&month=` | `200 {year, month, first_weekday, days_in_month, total_distance_km, total_activities, total_duration_minutes, days[], records[]}` |
| `GET` | `/leaderboard` | Bearer | `?scope=global\|friends&limit=20` | `200 {scope, total_runners, current_user_rank, entries[]}` |

### 4.3. Chi Tiết CLB, Sự Kiện & Tuyến GPS Art (`community_routes.py`)
| Method | Endpoint | Auth | Request | Response |
| :--- | :--- | :---: | :--- | :--- |
| `GET` | `/clubs/{club_id}/detail` | Bearer | — | `200 {club_id, name, description, member_count, is_joined, members[], events[]}` / `404` |
| `POST` | `/clubs/events/{event_id}/toggle-register` | Bearer | — | `200 ClubEventItem` / `404` |
| `GET` | `/gps-art/routes` | Public | `?lat=&lon=&city=&route_mode=shortest\|low_traffic&target_distance_km=` (tùy chọn, `target_distance_km` trong `0.3..50.0`) | `200 GpsArtRouteItem[]` (khi có `lat, lon`: sinh tuyến vòng lặp bám 100% đường phố thật quanh điểm xuất phát `(lat, lon)`, ưu tiên 3 tầng: đích về gần xuất phát → giao thông thuận lợi → khớp `target_distance_km`, cắt bỏ đoạn thừa; mặc định trả tuyến mẫu từ DB) |
| `POST` | `/gps-art/match-drawing` | Public | `{points: RoutePoint[], snap_to_road: bool, name?, city?, route_mode?: "shortest"\|"low_traffic"\|"shape_distance", target_distance_km?: float (0.3..50.0), prune_redundant?: bool}` (`2..200` điểm; mặc định `route_mode="shortest"`, `prune_redundant=true`) | `200 {id, name, distance_km, city, icon_key, snapped, match_score, closed_loop, reason?, route_mode, pruned_segments, target_distance_km?, optimization_note?, points[]}` (bám 100% đường thật không cắt góc xuyên nhà dân, tắt `continue_straight`, siết ngưỡng snap `avg<=35m / single<=65m`, cắt bỏ đoạn thừa/nhánh cụt khi `prune_redundant=true`, hỗ trợ chọn đường ngắn nhất / ít xe cộ / giữ hình vẽ & co giãn theo `target_distance_km`) |
| `POST` | `/activities` | Bearer | bổ sung `route_points?: [{lat, lng}]` | `201 ActivityItem` (kèm `route_points`) |

### 4.4. Real-time Chat WebSocket (`chat_ws.py` + `chat_routes.py`)
- **WebSocket Endpoint:** `WS /ws/chat?token=<jwt>` (đóng code `4001` nếu token thiếu/hết hạn/thu hồi).
- **REST đánh dấu đã đọc:** `POST /chat/conversations/{conversation_id}/read` (Bearer) → `200 {"updated": int}` và phát sự kiện `read_receipt` qua WebSocket.
- **Presence thực tế:** `GET /chat/conversations` trả `is_online: true` khi đối phương đang có kết nối WebSocket hoạt động.
- **Sự kiện Client → Server (JSON):**
  - `{"type": "message", "conversation_id": "dm_1_2"|"club_1", "receiver_id": int?, "club_id": int?, "content": str}` → lưu DB + phát `{"type": "new_message", "conversation_id": str, "message": ChatMessageResponse}` cho người gửi & người nhận/thành viên CLB.
  - `{"type": "typing", "conversation_id": str, "is_typing": bool}` → phát `{"type": "typing", "conversation_id": str, "user_id": int, "user_name": str, "is_typing": bool}` tới các thành viên khác trong hội thoại.
  - `{"type": "read", "conversation_id": str}` → cập nhật `is_read = True` trong DB + phát `{"type": "read_receipt", "conversation_id": str, "reader_id": int}`.
- **Sự kiện Server → Client tự động:**
  - `{"type": "presence", "user_id": int, "is_online": bool}` khi kết nối/ngắt kết nối.

## 5. Ranh Giới Sở Hữu (Dev-Squad Disjoint Ownership)
- `backend-dev`: `runtrack_backend/{models.py, schemas.py, services.py, main.py, progress_routes.py, community_routes.py, seed.py, docker-compose.yml, .env.example}`, `Others/database/runtrack_schema_and_seed.sql`
- `ui-ux-dev`: `app/**` (bao gồm `app/build.gradle.kts`, `AndroidManifest.xml`, `local.properties.example`, `network/**`, Progress/Leaderboard/Club/Auth/Profile/GpsArt/Tracking/RunSummary)
- `tester`: `runtrack_backend/test_*.py`, `runtrack_backend/RunTrack_API.postman_collection.json`, `Others/postman/RunTrack_API.postman_collection.json`
