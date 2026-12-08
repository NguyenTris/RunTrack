import { useState, type FormEvent } from "react";
import { formatPace, toDatetimeLocalValue } from "../core/formatters";
import type {
  AdminActivityCreate,
  AdminActivityItem,
  AdminActivityUpdate,
  AdminUserItem,
} from "../core/types";
import { Modal } from "./components/Modal";

const ACTIVITY_TYPES = ["Ngoài trời", "Máy chạy", "Trail", "Thi đấu"];

interface ActivityModalProps {
  editing: AdminActivityItem | null;
  users: AdminUserItem[];
  busy: boolean;
  onClose: () => void;
  onCreate: (payload: AdminActivityCreate) => Promise<void>;
  onUpdate: (activityId: string, payload: AdminActivityUpdate) => Promise<void>;
}

interface ActivityFormState {
  title: string; activityType: string; distanceKm: string; durationSec: string;
  calories: string; heartRate: string; startTime: string;
}

function ActivityFields({
  form, onPatch,
}: {
  form: ActivityFormState; onPatch: (patch: Partial<ActivityFormState>) => void;
}) {
  const dist = Number(form.distanceKm);
  const dur = Number(form.durationSec);
  const estPace = dist > 0 && dur > 0 ? Math.round(dur / dist) : 0;
  return (
    <>
      <div className="form-row">
        <div className="form-group">
          <label htmlFor="a-title">Tiêu đề buổi chạy</label>
          <input id="a-title" type="text" className="form-input" value={form.title} onChange={(e) => onPatch({ title: e.target.value })} required />
        </div>
        <div className="form-group">
          <label htmlFor="a-type">Loại hoạt động</label>
          <select id="a-type" className="form-select" value={form.activityType} onChange={(e) => onPatch({ activityType: e.target.value })}>
            {ACTIVITY_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}
          </select>
        </div>
      </div>
      <div className="form-row">
        <div className="form-group">
          <label htmlFor="a-dist">Quãng đường (km)</label>
          <input id="a-dist" type="number" step="0.01" min="0.1" className="form-input" value={form.distanceKm} onChange={(e) => onPatch({ distanceKm: e.target.value })} required />
        </div>
        <div className="form-group">
          <label htmlFor="a-dur">Thời lượng (giây) • Pace: {formatPace(estPace)}</label>
          <input id="a-dur" type="number" min="1" className="form-input" value={form.durationSec} onChange={(e) => onPatch({ durationSec: e.target.value })} required />
        </div>
      </div>
      <div className="form-row">
        <div className="form-group">
          <label htmlFor="a-cal">Calories (tùy chọn)</label>
          <input id="a-cal" type="number" min="0" className="form-input" value={form.calories} onChange={(e) => onPatch({ calories: e.target.value })} placeholder="Tự tính nếu để trống" />
        </div>
        <div className="form-group">
          <label htmlFor="a-hr">Nhịp tim TB (bpm)</label>
          <input id="a-hr" type="number" min="30" max="250" className="form-input" value={form.heartRate} onChange={(e) => onPatch({ heartRate: e.target.value })} placeholder="VD: 148" />
        </div>
      </div>
      <div className="form-group">
        <label htmlFor="a-start">Thời điểm chạy</label>
        <input id="a-start" type="datetime-local" className="form-input" value={form.startTime} onChange={(e) => onPatch({ startTime: e.target.value })} />
      </div>
    </>
  );
}

export function ActivityModal({ editing, users, busy, onClose, onCreate, onUpdate }: ActivityModalProps) {
  const [userId, setUserId] = useState(String(editing?.user_id ?? users[0]?.id ?? 1));
  const [form, setForm] = useState<ActivityFormState>({
    title: editing?.title ?? "Buổi chạy bộ",
    activityType: editing?.activity_type ?? "Ngoài trời",
    distanceKm: String(editing?.distance_km ?? "5"),
    durationSec: String(editing?.duration_seconds ?? "1800"),
    calories: editing ? String(editing.calories_burned) : "",
    heartRate: editing?.avg_heart_rate ? String(editing.avg_heart_rate) : "",
    startTime: toDatetimeLocalValue(editing?.start_time),
  });

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const base = {
      title: form.title.trim(), activity_type: form.activityType,
      distance_km: Number(form.distanceKm), duration_seconds: Number(form.durationSec),
      calories_burned: form.calories.trim() ? Number(form.calories) : undefined,
      avg_heart_rate: form.heartRate.trim() ? Number(form.heartRate) : undefined,
      start_time: form.startTime ? new Date(form.startTime).toISOString() : undefined,
    };
    await (editing ? onUpdate(editing.id, base) : onCreate({ ...base, user_id: Number(userId) }));
  }

  return (
    <Modal title={editing ? "Chỉnh sửa buổi chạy" : "Thêm buổi chạy mới"} onClose={onClose}>
      <form onSubmit={handleSubmit}>
        {!editing && (
          <div className="form-group">
            <label htmlFor="a-uid">Vận động viên</label>
            <select id="a-uid" className="form-select" value={userId} onChange={(e) => setUserId(e.target.value)} required>
              {users.map((u) => <option key={u.id} value={u.id}>#{u.id} — {u.full_name} ({u.email})</option>)}
            </select>
          </div>
        )}
        <ActivityFields form={form} onPatch={(p) => setForm((prev) => ({ ...prev, ...p }))} />
        <div className="modal-footer">
          <button type="button" className="btn" onClick={onClose} disabled={busy}>Hủy</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? "Đang lưu..." : editing ? "Cập nhật" : "Tạo buổi chạy"}
          </button>
        </div>
      </form>
    </Modal>
  );
}
