import { useState, type FormEvent } from "react";
import type { AdminUserCreate, AdminUserItem, AdminUserUpdate, UserRole } from "../core/types";
import { Modal } from "./components/Modal";

interface UserModalProps {
  editing: AdminUserItem | null;
  isSelfAdmin?: boolean;
  busy: boolean;
  onClose: () => void;
  onCreate: (payload: AdminUserCreate) => Promise<void>;
  onUpdate: (userId: number, payload: AdminUserUpdate) => Promise<void>;
}

function CredentialsFields({
  email, password, onEmail, onPassword,
}: {
  email: string; password: string; onEmail: (v: string) => void; onPassword: (v: string) => void;
}) {
  return (
    <>
      <div className="form-group">
        <label htmlFor="u-email">Email</label>
        <input id="u-email" type="email" className="form-input" value={email} onChange={(e) => onEmail(e.target.value)} required />
      </div>
      <div className="form-group">
        <label htmlFor="u-pass">Mật khẩu (tối thiểu 6 ký tự)</label>
        <input id="u-pass" type="password" minLength={6} className="form-input" value={password} onChange={(e) => onPassword(e.target.value)} required />
      </div>
    </>
  );
}

function BodyMetricsFields({
  heightCm, weightKg, onHeight, onWeight,
}: {
  heightCm: string; weightKg: string; onHeight: (v: string) => void; onWeight: (v: string) => void;
}) {
  return (
    <div className="form-row">
      <div className="form-group">
        <label htmlFor="u-height">Chiều cao (cm)</label>
        <input id="u-height" type="number" step="0.5" min="50" max="260" className="form-input" value={heightCm} onChange={(e) => onHeight(e.target.value)} placeholder="VD: 170" />
      </div>
      <div className="form-group">
        <label htmlFor="u-weight">Cân nặng (kg)</label>
        <input id="u-weight" type="number" step="0.5" min="20" max="300" className="form-input" value={weightKg} onChange={(e) => onWeight(e.target.value)} placeholder="VD: 65" />
      </div>
    </div>
  );
}

function RoleGoalFields({
  fullName, role, weeklyGoal, isSelfAdmin, onFullName, onRole, onWeeklyGoal,
}: {
  fullName: string; role: UserRole; weeklyGoal: string; isSelfAdmin?: boolean;
  onFullName: (v: string) => void; onRole: (v: UserRole) => void; onWeeklyGoal: (v: string) => void;
}) {
  return (
    <>
      <div className="form-group">
        <label htmlFor="u-name">Họ và tên</label>
        <input id="u-name" type="text" className="form-input" value={fullName} onChange={(e) => onFullName(e.target.value)} required />
      </div>
      <div className="form-row">
        <div className="form-group">
          <label htmlFor="u-role">Vai trò</label>
          <select id="u-role" className="form-select" value={role} disabled={isSelfAdmin} onChange={(e) => onRole(e.target.value as UserRole)}>
            <option value="user">User</option>
            <option value="admin">Admin</option>
          </select>
        </div>
        <div className="form-group">
          <label htmlFor="u-goal">Mục tiêu tuần (km)</label>
          <input id="u-goal" type="number" step="0.5" min="1" className="form-input" value={weeklyGoal} onChange={(e) => onWeeklyGoal(e.target.value)} required />
        </div>
      </div>
    </>
  );
}

export function UserModal({ editing, isSelfAdmin, busy, onClose, onCreate, onUpdate }: UserModalProps) {
  const [email, setEmail] = useState(editing?.email ?? "");
  const [password, setPassword] = useState("");
  const [fullName, setFullName] = useState(editing?.full_name ?? "");
  const [role, setRole] = useState<UserRole>(editing?.role ?? "user");
  const [weeklyGoal, setWeeklyGoal] = useState(String(editing?.weekly_goal_km ?? 40));
  const [heightCm, setHeightCm] = useState(editing?.height_cm ? String(editing.height_cm) : "");
  const [weightKg, setWeightKg] = useState(editing?.weight_kg ? String(editing.weight_kg) : "");

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const common = {
      full_name: fullName.trim(), role, weekly_goal_km: Number(weeklyGoal) || 40,
      height_cm: heightCm.trim() ? Number(heightCm) : undefined,
      weight_kg: weightKg.trim() ? Number(weightKg) : undefined,
    };
    if (editing) {
      await onUpdate(editing.id, { ...common, new_password: password.trim() || undefined });
      return;
    }
    await onCreate({ ...common, email: email.trim(), password });
  }

  return (
    <Modal title={editing ? `Chỉnh sửa: ${editing.email}` : "Thêm người dùng mới"} onClose={onClose}>
      <form onSubmit={handleSubmit}>
        {!editing && <CredentialsFields email={email} password={password} onEmail={setEmail} onPassword={setPassword} />}
        <RoleGoalFields fullName={fullName} role={role} weeklyGoal={weeklyGoal} isSelfAdmin={isSelfAdmin} onFullName={setFullName} onRole={setRole} onWeeklyGoal={setWeeklyGoal} />
        <BodyMetricsFields heightCm={heightCm} weightKg={weightKg} onHeight={setHeightCm} onWeight={setWeightKg} />
        {editing && (
          <div className="form-group">
            <label htmlFor="u-new-pass">Đặt lại mật khẩu mới (tùy chọn)</label>
            <input id="u-new-pass" type="password" minLength={6} className="form-input" value={password} onChange={(e) => setPassword(e.target.value)} placeholder="Để trống nếu không đổi mật khẩu" />
          </div>
        )}
        <div className="modal-footer">
          <button type="button" className="btn" onClick={onClose} disabled={busy}>Hủy</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? "Đang lưu..." : editing ? "Cập nhật" : "Tạo người dùng"}
          </button>
        </div>
      </form>
    </Modal>
  );
}
