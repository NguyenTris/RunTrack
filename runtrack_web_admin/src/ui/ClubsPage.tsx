import { useCallback, useState, type FormEvent } from "react";
import { Download, Pencil, Plus, Search, Trash2, Users } from "lucide-react";
import type { AdminApi } from "../core/apiClient";
import { formatDate, formatNumber } from "../core/formatters";
import type { ClubResponse, ClubsQueryParams, SortOrder } from "../core/types";
import { ClubMembersModal } from "./ClubMembersModal";
import { ClubModal } from "./ClubModal";
import { downloadCsvFile } from "./components/downloadCsv";
import { ConfirmDeleteModal, EmptyState, ErrorBanner, LoadingState } from "./components/StatusViews";
import { BulkActionBar, PaginationBar, SortableHeader } from "./components/TableControls";
import type { NotifyFn } from "./components/Toast";
import { usePagedCrud } from "./usePagedCrud";

type ClubSortField = NonNullable<ClubsQueryParams["sort_by"]>;

interface ClubsTableProps {
  clubs: ClubResponse[]; selectedIds: number[]; sortBy: ClubSortField; order: SortOrder;
  onSort: (f: ClubSortField) => void; onToggleSelect: (id: number) => void; onToggleAll: () => void;
  onManageMembers: (club: ClubResponse) => void; onEdit: (club: ClubResponse) => void; onDelete: (club: ClubResponse) => void;
}

function ClubsTable(p: ClubsTableProps) {
  const allSelected = p.clubs.length > 0 && p.clubs.every((c) => p.selectedIds.includes(c.club_id));
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th className="checkbox-cell"><input type="checkbox" aria-label="Chọn tất cả" checked={allSelected} onChange={p.onToggleAll} /></th>
            <SortableHeader label="ID" field="id" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Tên câu lạc bộ" field="name" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <th>Mô tả</th>
            <SortableHeader label="Thành viên" field="member_count" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <SortableHeader label="Ngày tạo" field="created_at" activeField={p.sortBy} order={p.order} onSort={p.onSort} />
            <th>Thao tác</th>
          </tr>
        </thead>
        <tbody>
          {p.clubs.map((club) => (
            <tr key={club.club_id}>
              <td className="checkbox-cell"><input type="checkbox" checked={p.selectedIds.includes(club.club_id)} onChange={() => p.onToggleSelect(club.club_id)} /></td>
              <td>#{club.club_id}</td>
              <td style={{ fontWeight: 600 }}>{club.name}</td>
              <td className="muted" style={{ maxWidth: 360 }}>{club.description || "Chưa có mô tả"}</td>
              <td><button type="button" className="btn btn-sm" onClick={() => p.onManageMembers(club)}><Users size={13} /> {formatNumber(club.member_count)}</button></td>
              <td>{formatDate(club.created_at)}</td>
              <td>
                <div className="actions-cell">
                  <button type="button" className="btn btn-sm" onClick={() => p.onEdit(club)}><Pencil size={14} /> Sửa</button>
                  <button type="button" className="btn btn-sm btn-danger" onClick={() => p.onDelete(club)}><Trash2 size={14} /> Xóa</button>
                </div>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function exportClubsCsv(clubs: ClubResponse[]) {
  downloadCsvFile("runtrack_clubs.csv", clubs, [
    { header: "ID", value: (c) => c.club_id }, { header: "Tên CLB", value: (c) => c.name },
    { header: "Mô tả", value: (c) => c.description }, { header: "Số thành viên", value: (c) => c.member_count },
    { header: "Ngày tạo", value: (c) => formatDate(c.created_at) },
  ]);
}

function ClubsModals({
  api, busy, editing, modalOpen, membersClub, deleting, bulkOpen, selectedIds, notify,
  onCloseModal, onCloseMembers, onMembersChanged, onCancelDelete, onCancelBulk, runAction,
}: {
  api: AdminApi; busy: boolean; editing: ClubResponse | null; modalOpen: boolean;
  membersClub: ClubResponse | null; deleting: ClubResponse | null; bulkOpen: boolean; selectedIds: number[];
  notify?: NotifyFn; onCloseModal: () => void; onCloseMembers: () => void; onMembersChanged: () => void;
  onCancelDelete: () => void; onCancelBulk: () => void;
  runAction: (action: () => Promise<unknown>, msg: string, onDone?: () => void) => Promise<void>;
}) {
  return (
    <>
      {modalOpen && (
        <ClubModal
          editing={editing} busy={busy} onClose={onCloseModal}
          onCreate={(p) => runAction(() => api.createClub(p), "Đã tạo câu lạc bộ mới", onCloseModal)}
          onUpdate={(id, p) => runAction(() => api.updateClub(id, p), "Đã cập nhật câu lạc bộ", onCloseModal)}
        />
      )}
      {membersClub && (
        <ClubMembersModal api={api} club={membersClub} notify={notify} onClose={onCloseMembers} onChanged={onMembersChanged} />
      )}
      {deleting && (
        <ConfirmDeleteModal
          title="Xóa câu lạc bộ" description={`Bạn có chắc muốn xóa câu lạc bộ "${deleting.name}"?`}
          busy={busy} onCancel={onCancelDelete}
          onConfirm={() => void runAction(() => api.deleteClub(deleting.club_id), "Đã xóa câu lạc bộ", onCancelDelete)}
        />
      )}
      {bulkOpen && (
        <ConfirmDeleteModal
          title="Xóa hàng loạt câu lạc bộ" description={`Xác nhận xóa ${selectedIds.length} câu lạc bộ đã chọn?`}
          busy={busy} onCancel={onCancelBulk}
          onConfirm={() => void runAction(() => api.bulkDeleteClubs(selectedIds), `Đã xóa ${selectedIds.length} câu lạc bộ`, onCancelBulk)}
        />
      )}
    </>
  );
}

export function ClubsPage({ api, notify }: { api: AdminApi; notify?: NotifyFn }) {
  const fetcher = useCallback((q: ClubsQueryParams) => api.getClubs(q), [api]);
  const s = usePagedCrud<ClubResponse, ClubsQueryParams, number>(fetcher, { q: "", sort_by: "id", order: "asc", page: 1, limit: 20 }, notify);
  const [searchInput, setSearchInput] = useState("");
  const [editing, setEditing] = useState<ClubResponse | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [membersClub, setMembersClub] = useState<ClubResponse | null>(null);
  const [deleting, setDeleting] = useState<ClubResponse | null>(null);
  const [bulkOpen, setBulkOpen] = useState(false);
  const onSearch = (e: FormEvent) => { e.preventDefault(); s.setQuery((prev) => ({ ...prev, q: searchInput.trim(), page: 1 })); };
  return (
    <section>
      <div className="page-header">
        <div><h1 className="page-title">Quản lý câu lạc bộ</h1><p className="page-subtitle">Tìm kiếm, sắp xếp và quản lý thành viên câu lạc bộ chạy bộ</p></div>
        <button type="button" className="btn btn-primary" onClick={() => { setEditing(null); setModalOpen(true); }}><Plus size={16} /> Thêm CLB</button>
      </div>
      <form className="toolbar" onSubmit={onSearch}>
        <div className="search-box"><Search size={16} className="muted" /><input type="text" placeholder="Tìm theo tên hoặc mô tả câu lạc bộ..." value={searchInput} onChange={(e) => setSearchInput(e.target.value)} /></div>
        <button type="submit" className="btn">Tìm kiếm</button>
        <button type="button" className="btn" onClick={() => { exportClubsCsv(s.pageData.items); notify?.("Đã xuất file CSV câu lạc bộ"); }}><Download size={15} /> Xuất CSV</button>
      </form>
      <BulkActionBar count={s.selectedIds.length} label="câu lạc bộ" onBulkDelete={() => setBulkOpen(true)} />
      {s.error && <ErrorBanner message={s.error} onDismiss={() => s.setError("")} />}
      {s.loading ? <LoadingState message="Đang tải danh sách câu lạc bộ..." /> : s.pageData.items.length === 0 ? <EmptyState message="Không tìm thấy câu lạc bộ nào." /> : (
        <>
          <ClubsTable clubs={s.pageData.items} selectedIds={s.selectedIds} sortBy={s.query.sort_by ?? "id"} order={s.query.order ?? "asc"} onSort={(f) => s.setQuery((p) => ({ ...p, page: 1, sort_by: f, order: p.sort_by === f && p.order === "asc" ? "desc" : "asc" }))} onToggleSelect={(id) => s.setSelectedIds((p) => (p.includes(id) ? p.filter((x) => x !== id) : [...p, id]))} onToggleAll={() => s.setSelectedIds(s.selectedIds.length === s.pageData.items.length ? [] : s.pageData.items.map((c) => c.club_id))} onManageMembers={setMembersClub} onEdit={(c) => { setEditing(c); setModalOpen(true); }} onDelete={setDeleting} />
          <PaginationBar page={s.pageData.page} totalPages={s.pageData.total_pages} total={s.pageData.total} limit={s.pageData.limit} onPageChange={(p) => s.setQuery((prev) => ({ ...prev, page: p }))} onLimitChange={(l) => s.setQuery((prev) => ({ ...prev, limit: l, page: 1 }))} />
        </>
      )}
      <ClubsModals api={api} busy={s.busy} editing={editing} modalOpen={modalOpen} membersClub={membersClub} deleting={deleting} bulkOpen={bulkOpen} selectedIds={s.selectedIds} notify={notify} onCloseModal={() => setModalOpen(false)} onCloseMembers={() => setMembersClub(null)} onMembersChanged={s.reload} onCancelDelete={() => setDeleting(null)} onCancelBulk={() => setBulkOpen(false)} runAction={s.runAction} />
    </section>
  );
}
