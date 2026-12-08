import { useCallback, useState, type FormEvent } from "react";
import { Download, Footprints, Pencil, Plus, Search, Trash2 } from "lucide-react";
import type { AdminApi } from "../core/apiClient";
import { formatDate, formatKm, formatNumber } from "../core/formatters";
import type { AdminUserItem, SortOrder, UserRole, UsersQueryParams } from "../core/types";
import { downloadCsvFile } from "./components/downloadCsv";
import { ConfirmDeleteModal, EmptyState, ErrorBanner, LoadingState } from "./components/StatusViews";
import { BulkActionBar, PaginationBar, SortableHeader } from "./components/TableControls";
import type { NotifyFn } from "./components/Toast";
import { usePagedCrud } from "./usePagedCrud";
import { UserModal } from "./UserModal";

type UserSortField = NonNullable<UsersQueryParams["sort_by"]>;

function UserRow({
  user, isSelf, selected, onToggle, onViewActivities, onEdit, onDelete,
}: {
  user: AdminUserItem; isSelf: boolean; selected: boolean; onToggle: () => void;
  onViewActivities: () => void; onEdit: () => void; onDelete: () => void;
}) {
  return (
    <tr>
      <td className="checkbox-cell">
        <input type="checkbox" disabled={isSelf} checked={selected} onChange={onToggle} />
      </td>
      <td>#{user.id}</td>
      <td>
        <button type="button" className="link-btn" onClick={onViewActivities}>{user.full_name}</button>
        <div className="muted">{user.email}</div>
      </td>
      <td><span className={`badge ${user.role === "admin" ? "badge-admin" : "badge-user"}`}>{user.role}</span></td>
      <td>{formatKm(user.weekly_goal_km)}</td>
      <td>{formatNumber(user.activities_count)}</td>
      <td style={{ fontWeight: 600 }}>{formatKm(user.total_distance_km)}</td>
      <td>{formatDate(user.created_at)}</td>
      <td>
        <div className="actions-cell">
          <button type="button" className="btn btn-sm" title="Xem buổi chạy" onClick={onViewActivities}><Footprints size={14} /></button>
          <button type="button" className="btn btn-sm" onClick={onEdit}><Pencil size={14} /> Sửa</button>
          <button type="button" className="btn btn-sm btn-danger" disabled={isSelf} onClick={onDelete}><Trash2 size={14} /> Xóa</button>
        </div>
      </td>
    </tr>
  );
}

interface UsersTableProps {
  users: AdminUserItem[]; adminEmail: string; selectedIds: number[];
  sortBy: UserSortField; order: SortOrder; onSort: (f: UserSortField) => void;
  onToggleSelect: (id: number) => void; onToggleAll: () => void;
  onViewActivities: (uid: number) => void; onEdit: (u: AdminUserItem) => void; onDelete: (u: AdminUserItem) => void;
}

function UsersTable(p: UsersTableProps) {
  const selectable = p.users.filter((u) => u.email !== p.adminEmail);
  const allSelected = selectable.length > 0 && selectable.every((u) => p.selectedIds.includes(u.id));
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th className="checkbox-cell"><input type="checkbox" aria-label="Chọn tất cả" checked={allSelected} onChange={p.onToggleAll} /></th>
            <SortableHeader label="ID" field="id" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Người dùng" field="full_name" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <th>Vai trò</th>
            <th>Mục tiêu tuần</th>
            <SortableHeader label="Buổi chạy" field="activities_count" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Tổng km" field="total_distance_km" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Ngày tạo" field="created_at" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <th>Thao tác</th>
          </tr>
        </thead>
        <tbody>
          {p.users.map((u) => (
            <UserRow
              key={u.id} user={u} isSelf={u.email === p.adminEmail}
              selected={p.selectedIds.includes(u.id)} onToggle={() => p.onToggleSelect(u.id)}
              onViewActivities={() => p.onViewActivities(u.id)} onEdit={() => p.onEdit(u)} onDelete={() => p.onDelete(u)}
            />
          ))}
        </tbody>
      </table>
    </div>
  );
}

function UsersToolbar({
  q, role, onQ, onRole, onSubmit, onExport,
}: {
  q: string; role: "" | UserRole; onQ: (v: string) => void; onRole: (v: "" | UserRole) => void;
  onSubmit: (e: FormEvent) => void; onExport: () => void;
}) {
  return (
    <form className="toolbar" onSubmit={onSubmit}>
      <div className="search-box">
        <Search size={16} className="muted" />
        <input type="text" placeholder="Tìm theo tên hoặc email..." value={q} onChange={(e) => onQ(e.target.value)} />
      </div>
      <select className="form-select filter-select" aria-label="Lọc vai trò" value={role} onChange={(e) => onRole(e.target.value as "" | UserRole)}>
        <option value="">Tất cả vai trò</option>
        <option value="user">User</option>
        <option value="admin">Admin</option>
      </select>
      <button type="submit" className="btn">Tìm kiếm</button>
      <button type="button" className="btn" onClick={onExport}><Download size={15} /> Xuất CSV</button>
    </form>
  );
}

function exportUsersCsv(items: AdminUserItem[]) {
  downloadCsvFile("runtrack_users.csv", items, [
    { header: "ID", value: (u) => u.id }, { header: "Họ tên", value: (u) => u.full_name },
    { header: "Email", value: (u) => u.email }, { header: "Vai trò", value: (u) => u.role },
    { header: "Chiều cao (cm)", value: (u) => u.height_cm ?? "" }, { header: "Cân nặng (kg)", value: (u) => u.weight_kg ?? "" },
    { header: "Mục tiêu tuần (km)", value: (u) => u.weekly_goal_km }, { header: "Số buổi chạy", value: (u) => u.activities_count },
    { header: "Tổng km", value: (u) => u.total_distance_km }, { header: "Ngày tạo", value: (u) => formatDate(u.created_at) },
  ]);
}

function UsersModals({
  api, adminEmail, busy, editing, modalOpen, deleting, bulkOpen, selectedIds,
  onCloseModal, onCancelDelete, onCancelBulk, runAction,
}: {
  api: AdminApi; adminEmail: string; busy: boolean; editing: AdminUserItem | null; modalOpen: boolean;
  deleting: AdminUserItem | null; bulkOpen: boolean; selectedIds: number[];
  onCloseModal: () => void; onCancelDelete: () => void; onCancelBulk: () => void;
  runAction: (action: () => Promise<unknown>, msg: string, onDone?: () => void) => Promise<void>;
}) {
  return (
    <>
      {modalOpen && (
        <UserModal
          editing={editing} isSelfAdmin={editing?.email === adminEmail} busy={busy} onClose={onCloseModal}
          onCreate={(p) => runAction(() => api.createUser(p), "Đã tạo người dùng mới", onCloseModal)}
          onUpdate={(id, p) => runAction(() => api.updateUser(id, p), "Đã cập nhật người dùng", onCloseModal)}
        />
      )}
      {deleting && (
        <ConfirmDeleteModal
          title="Xóa người dùng" description={`Bạn có chắc muốn xóa tài khoản ${deleting.full_name} (${deleting.email})?`}
          busy={busy} onCancel={onCancelDelete}
          onConfirm={() => void runAction(() => api.deleteUser(deleting.id), "Đã xóa người dùng", onCancelDelete)}
        />
      )}
      {bulkOpen && (
        <ConfirmDeleteModal
          title="Xóa hàng loạt người dùng" description={`Xác nhận xóa ${selectedIds.length} người dùng đã chọn?`}
          busy={busy} onCancel={onCancelBulk}
          onConfirm={() => void runAction(() => api.bulkDeleteUsers(selectedIds), `Đã xóa ${selectedIds.length} người dùng`, onCancelBulk)}
        />
      )}
    </>
  );
}

export function UsersPage({ api, adminEmail = "", notify, onViewActivities = () => {} }: {
  api: AdminApi; adminEmail?: string; notify?: NotifyFn; onViewActivities?: (userId: number) => void;
}) {
  const fetcher = useCallback((q: UsersQueryParams) => api.getUsers(q), [api]);
  const s = usePagedCrud<AdminUserItem, UsersQueryParams, number>(fetcher, { q: "", role: "", sort_by: "id", order: "asc", page: 1, limit: 20 }, notify);
  const [searchInput, setSearchInput] = useState("");
  const [editing, setEditing] = useState<AdminUserItem | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [deleting, setDeleting] = useState<AdminUserItem | null>(null);
  const [bulkOpen, setBulkOpen] = useState(false);
  const toggleAll = () => {
    const ids = s.pageData.items.filter((u) => u.email !== adminEmail).map((u) => u.id);
    s.setSelectedIds(ids.length > 0 && ids.every((id) => s.selectedIds.includes(id)) ? [] : ids);
  };
  return (
    <section>
      <div className="page-header">
        <div><h1 className="page-title">Quản lý người dùng</h1><p className="page-subtitle">Tìm kiếm, lọc vai trò, sắp xếp, đặt lại mật khẩu và quản lý tài khoản</p></div>
        <button type="button" className="btn btn-primary" onClick={() => { setEditing(null); setModalOpen(true); }}><Plus size={16} /> Thêm người dùng</button>
      </div>
      <UsersToolbar q={searchInput} role={s.query.role ?? ""} onQ={setSearchInput} onRole={(r) => s.setQuery((p) => ({ ...p, role: r, page: 1 }))} onSubmit={(e) => { e.preventDefault(); s.setQuery((p) => ({ ...p, q: searchInput.trim(), page: 1 })); }} onExport={() => { exportUsersCsv(s.pageData.items); notify?.("Đã xuất file CSV người dùng"); }} />
      <BulkActionBar count={s.selectedIds.length} label="người dùng" onBulkDelete={() => setBulkOpen(true)} />
      {s.error && <ErrorBanner message={s.error} onDismiss={() => s.setError("")} />}
      {s.loading ? <LoadingState message="Đang tải danh sách người dùng..." /> : s.pageData.items.length === 0 ? <EmptyState message="Không tìm thấy người dùng nào." /> : (
        <>
          <UsersTable users={s.pageData.items} adminEmail={adminEmail} selectedIds={s.selectedIds} sortBy={s.query.sort_by ?? "id"} order={s.query.order ?? "asc"} onSort={(f) => s.setQuery((p) => ({ ...p, page: 1, sort_by: f, order: p.sort_by === f && p.order === "asc" ? "desc" : "asc" }))} onToggleSelect={(id) => s.setSelectedIds((p) => (p.includes(id) ? p.filter((x) => x !== id) : [...p, id]))} onToggleAll={toggleAll} onViewActivities={onViewActivities} onEdit={(u) => { setEditing(u); setModalOpen(true); }} onDelete={setDeleting} />
          <PaginationBar page={s.pageData.page} totalPages={s.pageData.total_pages} total={s.pageData.total} limit={s.pageData.limit} onPageChange={(p) => s.setQuery((prev) => ({ ...prev, page: p }))} onLimitChange={(l) => s.setQuery((prev) => ({ ...prev, limit: l, page: 1 }))} />
        </>
      )}
      <UsersModals api={api} adminEmail={adminEmail} busy={s.busy} editing={editing} modalOpen={modalOpen} deleting={deleting} bulkOpen={bulkOpen} selectedIds={s.selectedIds} onCloseModal={() => setModalOpen(false)} onCancelDelete={() => setDeleting(null)} onCancelBulk={() => setBulkOpen(false)} runAction={s.runAction} />
    </section>
  );
}
