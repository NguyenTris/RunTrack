import { useCallback, useEffect, useState, type FormEvent } from "react";
import { Trash2, UserPlus } from "lucide-react";
import type { AdminApi } from "../core/apiClient";
import { formatDate } from "../core/formatters";
import type { AdminClubMemberItem, AdminUserItem, ClubResponse } from "../core/types";
import { Modal } from "./components/Modal";
import { EmptyState, ErrorBanner, LoadingState } from "./components/StatusViews";
import type { NotifyFn } from "./components/Toast";

function useClubMembersState(api: AdminApi, clubId: number, onChanged: () => void, notify?: NotifyFn) {
  const [members, setMembers] = useState<AdminClubMemberItem[]>([]);
  const [users, setUsers] = useState<AdminUserItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const loadData = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const [mList, uPage] = await Promise.all([api.getClubMembers(clubId), api.getUsers({ page: 1, limit: 100 })]);
      setMembers(mList);
      setUsers(uPage.items);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không thể tải danh sách thành viên");
    } finally {
      setLoading(false);
    }
  }, [api, clubId]);

  useEffect(() => { void loadData(); }, [loadData]);

  const mutateMember = async (action: () => Promise<unknown>, msg: string) => {
    setBusy(true);
    setError("");
    try {
      await action();
      notify?.(msg);
      await loadData();
      onChanged();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Thao tác thất bại");
    } finally {
      setBusy(false);
    }
  };

  return { members, users, loading, busy, error, setError, mutateMember };
}

function AddMemberBar({
  availableUsers, busy, onAdd,
}: {
  availableUsers: AdminUserItem[]; busy: boolean; onAdd: (userId: number, role: "member" | "admin") => Promise<void>;
}) {
  const [selectedUserId, setSelectedUserId] = useState("");
  const [role, setRole] = useState<"member" | "admin">("member");

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (!selectedUserId) return;
    await onAdd(Number(selectedUserId), role);
    setSelectedUserId("");
  }

  return (
    <form className="toolbar" onSubmit={handleSubmit} style={{ marginBottom: 12 }}>
      <select className="form-select" style={{ flex: 1 }} value={selectedUserId} onChange={(e) => setSelectedUserId(e.target.value)} disabled={busy || availableUsers.length === 0}>
        <option value="">{availableUsers.length ? "Chọn người dùng để thêm..." : "Tất cả user đã tham gia"}</option>
        {availableUsers.map((u) => <option key={u.id} value={u.id}>#{u.id} — {u.full_name} ({u.email})</option>)}
      </select>
      <select className="form-select" style={{ width: 115 }} value={role} onChange={(e) => setRole(e.target.value as "member" | "admin")} disabled={busy}>
        <option value="member">Member</option>
        <option value="admin">Admin</option>
      </select>
      <button type="submit" className="btn btn-primary btn-sm" disabled={busy || !selectedUserId}>
        <UserPlus size={14} /> Thêm
      </button>
    </form>
  );
}

export function ClubMembersModal({
  api, club, onClose, onChanged, notify,
}: {
  api: AdminApi; club: ClubResponse; onClose: () => void; onChanged: () => void; notify?: NotifyFn;
}) {
  const s = useClubMembersState(api, club.club_id, onChanged, notify);
  const memberIds = new Set(s.members.map((m) => m.user_id));
  const availableUsers = s.users.filter((u) => !memberIds.has(u.id));

  return (
    <Modal title={`Thành viên: ${club.name}`} onClose={onClose}>
      {s.error && <ErrorBanner message={s.error} onDismiss={() => s.setError("")} />}
      <AddMemberBar
        availableUsers={availableUsers} busy={s.busy}
        onAdd={(uid, role) => s.mutateMember(() => api.addClubMember(club.club_id, uid, role), "Đã thêm thành viên vào câu lạc bộ")}
      />
      {s.loading ? <LoadingState message="Đang tải thành viên..." /> : s.members.length === 0 ? (
        <EmptyState message="Câu lạc bộ chưa có thành viên nào." />
      ) : (
        <div className="member-list">
          {s.members.map((m) => (
            <div key={m.user_id} className="member-row">
              <div>
                <div style={{ fontWeight: 600 }}>{m.full_name} <span className="badge badge-user">{m.role}</span></div>
                <div className="muted" style={{ fontSize: 12 }}>{m.email} • Tham gia {formatDate(m.joined_at)}</div>
              </div>
              <button type="button" className="btn btn-sm btn-danger" disabled={s.busy} onClick={() => void s.mutateMember(() => api.removeClubMember(club.club_id, m.user_id), "Đã xóa thành viên khỏi câu lạc bộ")}>
                <Trash2 size={13} /> Xóa
              </button>
            </div>
          ))}
        </div>
      )}
      <div className="modal-footer">
        <button type="button" className="btn" onClick={onClose}>Đóng</button>
      </div>
    </Modal>
  );
}
