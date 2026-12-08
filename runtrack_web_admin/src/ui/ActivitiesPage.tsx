import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Download, Pencil, Plus, Search, Trash2 } from "lucide-react";
import type { AdminApi } from "../core/apiClient";
import { formatDateTime, formatDuration, formatKm, formatNumber, formatPace } from "../core/formatters";
import type { ActivitiesQueryParams, AdminActivityItem, AdminUserItem, SortOrder } from "../core/types";
import { ActivityModal } from "./ActivityModal";
import { downloadCsvFile } from "./components/downloadCsv";
import { ConfirmDeleteModal, EmptyState, ErrorBanner, LoadingState } from "./components/StatusViews";
import { BulkActionBar, PaginationBar, SortableHeader } from "./components/TableControls";
import type { NotifyFn } from "./components/Toast";
import { usePagedCrud } from "./usePagedCrud";

type ActSortField = NonNullable<ActivitiesQueryParams["sort_by"]>;

function ActivityRow({
  item, selected, onToggle, onEdit, onDelete,
}: {
  item: AdminActivityItem; selected: boolean; onToggle: () => void; onEdit: () => void; onDelete: () => void;
}) {
  return (
    <tr>
      <td className="checkbox-cell"><input type="checkbox" checked={selected} onChange={onToggle} /></td>
      <td>
        <div style={{ fontWeight: 600 }}>{item.user_full_name}</div>
        <div className="muted">#{item.user_id} • {item.user_email}</div>
      </td>
      <td>
        <div style={{ fontWeight: 500 }}>{item.title}</div>
        <div className="muted">{item.activity_type}{item.avg_heart_rate ? ` • ${item.avg_heart_rate} bpm` : ""}</div>
      </td>
      <td style={{ fontWeight: 600, color: "var(--accent)" }}>{formatKm(item.distance_km)}</td>
      <td>{formatDuration(item.duration_seconds)}</td>
      <td>{formatPace(item.avg_pace_seconds)}</td>
      <td>{formatNumber(item.calories_burned)} kcal</td>
      <td>{formatDateTime(item.start_time)}</td>
      <td>
        <div className="actions-cell">
          <button type="button" className="btn btn-sm" onClick={onEdit}><Pencil size={14} /> Sửa</button>
          <button type="button" className="btn btn-sm btn-danger" onClick={onDelete}><Trash2 size={14} /> Xóa</button>
        </div>
      </td>
    </tr>
  );
}

interface ActivitiesTableProps {
  items: AdminActivityItem[]; selectedIds: string[]; sortBy: ActSortField; order: SortOrder;
  onSort: (f: ActSortField) => void; onToggleSelect: (id: string) => void; onToggleAll: () => void;
  onEdit: (item: AdminActivityItem) => void; onDelete: (item: AdminActivityItem) => void;
}

function ActivitiesTable(p: ActivitiesTableProps) {
  const allSelected = p.items.length > 0 && p.items.every((i) => p.selectedIds.includes(i.id));
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th className="checkbox-cell"><input type="checkbox" aria-label="Chọn tất cả" checked={allSelected} onChange={p.onToggleAll} /></th>
            <th>Vận động viên</th>
            <th>Tiêu đề & Loại</th>
            <SortableHeader label="Quãng đường" field="distance_km" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Thời lượng" field="duration_seconds" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Pace TB" field="avg_pace_seconds" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Calories" field="calories_burned" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Thời điểm" field="start_time" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <th>Thao tác</th>
          </tr>
        </thead>
        <tbody>
          {p.items.map((item) => (
            <ActivityRow
              key={item.id} item={item} selected={p.selectedIds.includes(item.id)}
              onToggle={() => p.onToggleSelect(item.id)} onEdit={() => p.onEdit(item)} onDelete={() => p.onDelete(item)}
            />
          ))}
        </tbody>
      </table>
    </div>
  );
}

interface FilterDraft { q: string; userId: string; fromDate: string; toDate: string; minKm: string; maxKm: string; }
const EMPTY_DRAFT: FilterDraft = { q: "", userId: "", fromDate: "", toDate: "", minKm: "", maxKm: "" };

function ActivitiesToolbar({
  draft, users, onDraft, onApply, onReset, onExport,
}: {
  draft: FilterDraft; users: AdminUserItem[]; onDraft: (p: Partial<FilterDraft>) => void;
  onApply: (e: FormEvent) => void; onReset: () => void; onExport: () => void;
}) {
  return (
    <form className="toolbar" onSubmit={onApply}>
      <div className="search-box">
        <Search size={16} className="muted" />
        <input type="text" placeholder="Tìm tiêu đề, tên hoặc email..." value={draft.q} onChange={(e) => onDraft({ q: e.target.value })} />
      </div>
      <select className="form-select filter-select" aria-label="Lọc vận động viên" value={draft.userId} onChange={(e) => onDraft({ userId: e.target.value })}>
        <option value="">Tất cả vận động viên</option>
        {users.map((u) => <option key={u.id} value={u.id}>#{u.id} {u.full_name}</option>)}
      </select>
      <input type="date" className="form-input date-input" aria-label="Từ ngày" value={draft.fromDate} onChange={(e) => onDraft({ fromDate: e.target.value })} />
      <input type="date" className="form-input date-input" aria-label="Đến ngày" value={draft.toDate} onChange={(e) => onDraft({ toDate: e.target.value })} />
      <input type="number" step="0.5" min="0" className="form-input filter-num" placeholder="Từ (km)" value={draft.minKm} onChange={(e) => onDraft({ minKm: e.target.value })} />
      <input type="number" step="0.5" min="0" className="form-input filter-num" placeholder="Đến (km)" value={draft.maxKm} onChange={(e) => onDraft({ maxKm: e.target.value })} />
      <button type="submit" className="btn">Lọc</button>
      <button type="button" className="btn" onClick={onReset}>Đặt lại</button>
      <button type="button" className="btn" onClick={onExport}><Download size={15} /> Xuất CSV</button>
    </form>
  );
}

function exportActivitiesCsv(items: AdminActivityItem[]) {
  downloadCsvFile("runtrack_activities.csv", items, [
    { header: "ID", value: (a) => a.id }, { header: "User ID", value: (a) => a.user_id },
    { header: "Vận động viên", value: (a) => a.user_full_name }, { header: "Email", value: (a) => a.user_email },
    { header: "Tiêu đề", value: (a) => a.title }, { header: "Loại", value: (a) => a.activity_type },
    { header: "Quãng đường (km)", value: (a) => a.distance_km }, { header: "Thời lượng (s)", value: (a) => a.duration_seconds },
    { header: "Pace (s/km)", value: (a) => a.avg_pace_seconds }, { header: "Calories", value: (a) => a.calories_burned },
    { header: "Thời điểm", value: (a) => formatDateTime(a.start_time) },
  ]);
}

function useActivitiesController(api: AdminApi, initialUserId: number | null, onConsumeInitialUser?: () => void, notify?: NotifyFn) {
  const fetcher = useCallback((q: ActivitiesQueryParams) => api.getActivities(q), [api]);
  const crud = usePagedCrud<AdminActivityItem, ActivitiesQueryParams, string>(
    fetcher, { user_id: initialUserId ?? undefined, sort_by: "start_time", order: "desc", page: 1, limit: 20 }, notify
  );
  const [users, setUsers] = useState<AdminUserItem[]>([]);
  const [draft, setDraft] = useState<FilterDraft>({ ...EMPTY_DRAFT, userId: initialUserId ? String(initialUserId) : "" });

  useEffect(() => { void api.getUsers({ page: 1, limit: 100 }).then((r) => setUsers(r.items)).catch(() => {}); }, [api]);
  useEffect(() => {
    if (initialUserId) {
      setDraft((prev) => ({ ...prev, userId: String(initialUserId) }));
      crud.setQuery((prev) => ({ ...prev, user_id: initialUserId, page: 1 }));
      onConsumeInitialUser?.();
    }
  }, [initialUserId, onConsumeInitialUser, crud.setQuery]);

  const applyDraft = (e: FormEvent) => {
    e.preventDefault();
    crud.setQuery((prev) => ({
      ...prev, page: 1, q: draft.q.trim() || undefined,
      user_id: draft.userId ? Number(draft.userId) : undefined,
      from_date: draft.fromDate || undefined, to_date: draft.toDate || undefined,
      min_distance_km: draft.minKm ? Number(draft.minKm) : undefined,
      max_distance_km: draft.maxKm ? Number(draft.maxKm) : undefined,
    }));
  };
  const resetDraft = () => {
    setDraft(EMPTY_DRAFT);
    crud.setQuery({ sort_by: "start_time", order: "desc", page: 1, limit: crud.query.limit ?? 20 });
  };

  return { crud, users, draft, setDraft, applyDraft, resetDraft };
}

function ActivitiesModals({
  api, users, busy, editing, modalOpen, deleting, bulkOpen, selectedIds,
  onCloseModal, onCancelDelete, onCancelBulk, runAction,
}: {
  api: AdminApi; users: AdminUserItem[]; busy: boolean; editing: AdminActivityItem | null; modalOpen: boolean;
  deleting: AdminActivityItem | null; bulkOpen: boolean; selectedIds: string[];
  onCloseModal: () => void; onCancelDelete: () => void; onCancelBulk: () => void;
  runAction: (action: () => Promise<unknown>, msg: string, onDone?: () => void) => Promise<void>;
}) {
  return (
    <>
      {modalOpen && (
        <ActivityModal
          editing={editing} users={users} busy={busy} onClose={onCloseModal}
          onCreate={(p) => runAction(() => api.createActivity(p), "Đã tạo buổi chạy mới", onCloseModal)}
          onUpdate={(id, p) => runAction(() => api.updateActivity(id, p), "Đã cập nhật buổi chạy", onCloseModal)}
        />
      )}
      {deleting && (
        <ConfirmDeleteModal
          title="Xóa buổi chạy" description={`Xác nhận xóa buổi chạy "${deleting.title}" của ${deleting.user_full_name}?`}
          busy={busy} onCancel={onCancelDelete}
          onConfirm={() => void runAction(() => api.deleteActivity(deleting.id), "Đã xóa buổi chạy", onCancelDelete)}
        />
      )}
      {bulkOpen && (
        <ConfirmDeleteModal
          title="Xóa hàng loạt buổi chạy" description={`Xác nhận xóa ${selectedIds.length} buổi chạy đã chọn?`}
          busy={busy} onCancel={onCancelBulk}
          onConfirm={() => void runAction(() => api.bulkDeleteActivities(selectedIds), `Đã xóa ${selectedIds.length} buổi chạy`, onCancelBulk)}
        />
      )}
    </>
  );
}

export function ActivitiesPage({ api, initialUserId = null, onConsumeInitialUser, notify }: {
  api: AdminApi; initialUserId?: number | null; onConsumeInitialUser?: () => void; notify?: NotifyFn;
}) {
  const { crud: s, users, draft, setDraft, applyDraft, resetDraft } = useActivitiesController(api, initialUserId, onConsumeInitialUser, notify);
  const [editing, setEditing] = useState<AdminActivityItem | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [deleting, setDeleting] = useState<AdminActivityItem | null>(null);
  const [bulkOpen, setBulkOpen] = useState(false);
  return (
    <section>
      <div className="page-header">
        <div><h1 className="page-title">Quản lý buổi chạy</h1><p className="page-subtitle">Truy vấn theo vận động viên, khoảng ngày, quãng đường và tự động đồng bộ pace</p></div>
        <button type="button" className="btn btn-primary" onClick={() => { setEditing(null); setModalOpen(true); }}><Plus size={16} /> Thêm buổi chạy</button>
      </div>
      <ActivitiesToolbar draft={draft} users={users} onDraft={(p) => setDraft((prev) => ({ ...prev, ...p }))} onApply={applyDraft} onReset={resetDraft} onExport={() => { exportActivitiesCsv(s.pageData.items); notify?.("Đã xuất file CSV buổi chạy"); }} />
      <BulkActionBar count={s.selectedIds.length} label="buổi chạy" onBulkDelete={() => setBulkOpen(true)} />
      {s.error && <ErrorBanner message={s.error} onDismiss={() => s.setError("")} />}
      {s.loading ? <LoadingState message="Đang tải danh sách buổi chạy..." /> : s.pageData.items.length === 0 ? <EmptyState message="Không có buổi chạy nào khớp bộ lọc." /> : (
        <>
          <ActivitiesTable items={s.pageData.items} selectedIds={s.selectedIds} sortBy={s.query.sort_by ?? "start_time"} order={s.query.order ?? "desc"} onSort={(f) => s.setQuery((p) => ({ ...p, page: 1, sort_by: f, order: p.sort_by === f && p.order === "desc" ? "asc" : "desc" }))} onToggleSelect={(id) => s.setSelectedIds((p) => (p.includes(id) ? p.filter((x) => x !== id) : [...p, id]))} onToggleAll={() => s.setSelectedIds(s.selectedIds.length === s.pageData.items.length ? [] : s.pageData.items.map((i) => i.id))} onEdit={(i) => { setEditing(i); setModalOpen(true); }} onDelete={setDeleting} />
          <PaginationBar page={s.pageData.page} totalPages={s.pageData.total_pages} total={s.pageData.total} limit={s.pageData.limit} onPageChange={(p) => s.setQuery((prev) => ({ ...prev, page: p }))} onLimitChange={(l) => s.setQuery((prev) => ({ ...prev, limit: l, page: 1 }))} />
        </>
      )}
      <ActivitiesModals api={api} users={users} busy={s.busy} editing={editing} modalOpen={modalOpen} deleting={deleting} bulkOpen={bulkOpen} selectedIds={s.selectedIds} onCloseModal={() => setModalOpen(false)} onCancelDelete={() => setDeleting(null)} onCancelBulk={() => setBulkOpen(false)} runAction={s.runAction} />
    </section>
  );
}
