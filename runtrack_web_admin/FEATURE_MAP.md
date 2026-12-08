# FEATURE_MAP.md — RunTrack Web-Admin

## 1. Kiến trúc & Ranh giới Thư mục (Trust Pyramid: `web-js-ui`)
- `src/core/`: Logic thuần & HTTP client (`types.ts`, `apiClient.ts`, `formatters.ts`, `csvExport.ts`). **CẤM** dùng `window`, `document`, `localStorage` và **CẤM** import từ `src/ui/`.
- `src/ui/`: Giao diện React + Chart.js (Dark Athletic), nhận dữ liệu từ `src/core/`.

## 2. Luồng Tính Năng Bắt Buộc (Runtime UI Verification)
1. **Đăng nhập Admin (`/login`):**
   - Nhập `admin@runtrack.app` / `Admin@123` → gọi `POST /auth/login` → xác thực quyền qua `GET /admin/stats` → vào Dashboard.
   - Nếu tài khoản thường (`role="user"`) → báo lỗi quyền quản trị (403), không cho vào Dashboard.
   - Nút Đăng xuất → gọi `POST /auth/logout` và xóa token phiên.
2. **Dashboard Thống kê chính xác (`StatsDashboard`):**
   - Bộ lọc thời gian: `7 ngày`, `30 ngày`, `90 ngày`, hoặc `Tùy chọn (từ ngày – đến ngày)`.
   - Phân tách rõ KPI **Toàn hệ thống** và **Trong kỳ đã chọn** (kèm % tăng trưởng so với kỳ trước, số runner hoạt động, pace trung bình có trọng số).
   - Biểu đồ Quãng đường (km) và Số buổi chạy theo từng ngày liên tiếp trong kỳ.
   - Bảng xếp hạng Top Runners theo đúng kỳ đã chọn (chỉ tính người có chạy), hỗ trợ bấm để xem buổi chạy (drill-down).
3. **CRUD Người dùng (`UsersPage`):**
   - Tìm theo tên/email, lọc `role`, sắp xếp cột, phân trang (`{items, total, page, limit, total_pages}`).
   - Tạo/sửa đầy đủ (kèm chiều cao, cân nặng, đặt lại mật khẩu), chặn tự xóa/tự hạ quyền admin, xóa hàng loạt (bulk delete), xuất CSV, drill-down xem buổi chạy của user.
4. **CRUD Buổi chạy (`ActivitiesPage`):**
   - Tìm theo tiêu đề/tên/email, lọc theo người dùng (dropdown), khoảng ngày, quãng đường, sắp xếp cột, phân trang.
   - Tạo/sửa đầy đủ (chọn user bằng dropdown, chọn ngày giờ chạy, loại hoạt động, nhịp tim; tự tính lại pace), xóa hàng loạt, xuất CSV.
5. **CRUD Câu lạc bộ (`ClubsPage`):**
   - Tìm theo tên/mô tả, sắp xếp cột, phân trang, tạo/sửa/xóa, xóa hàng loạt, xuất CSV.
   - Quản lý thành viên CLB trực tiếp trong modal (xem danh sách, thêm user vào CLB, xóa thành viên).
