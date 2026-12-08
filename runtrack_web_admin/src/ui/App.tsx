import { useMemo, useState } from "react";
import { createAdminApi, type AdminApi } from "../core/apiClient";
import type { AdminSession, AdminTab } from "../core/types";
import { ActivitiesPage } from "./ActivitiesPage";
import "./admin-extras.css";
import { ClubsPage } from "./ClubsPage";
import { ToastContainer, useToast, type NotifyFn } from "./components/Toast";
import { LoginPage } from "./LoginPage";
import { clearSession, loadSession, saveSession } from "./sessionStorage";
import { Sidebar } from "./Sidebar";
import { StatsDashboard } from "./StatsDashboard";
import { UsersPage } from "./UsersPage";

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || "http://localhost:8000";

interface ActiveViewProps {
  tab: AdminTab;
  api: AdminApi;
  adminEmail: string;
  drillUserId: number | null;
  notify: NotifyFn;
  onDrillUser: (userId: number) => void;
  onClearDrillUser: () => void;
}

function ActiveView(props: ActiveViewProps) {
  if (props.tab === "users") {
    return (
      <UsersPage
        api={props.api}
        adminEmail={props.adminEmail}
        notify={props.notify}
        onViewActivities={props.onDrillUser}
      />
    );
  }
  if (props.tab === "activities") {
    return (
      <ActivitiesPage
        api={props.api}
        initialUserId={props.drillUserId}
        onConsumeInitialUser={props.onClearDrillUser}
        notify={props.notify}
      />
    );
  }
  if (props.tab === "clubs") {
    return <ClubsPage api={props.api} notify={props.notify} />;
  }
  return <StatsDashboard api={props.api} onSelectRunner={props.onDrillUser} />;
}

export function App() {
  const [session, setSession] = useState<AdminSession | null>(() => loadSession());
  const [activeTab, setActiveTab] = useState<AdminTab>("dashboard");
  const [drillUserId, setDrillUserId] = useState<number | null>(null);
  const { toasts, notify, dismiss } = useToast();
  const api = useMemo(() => createAdminApi(API_BASE_URL, session?.token ?? ""), [session?.token]);

  const handleLoginSuccess = (nextSession: AdminSession) => {
    saveSession(nextSession);
    setSession(nextSession);
    setActiveTab("dashboard");
    notify("Đăng nhập quản trị thành công");
  };

  const handleLogout = async () => {
    try { await api.logout(); } catch { /* Luôn xóa phiên local */ }
    clearSession();
    setSession(null);
  };

  if (!session) {
    return <LoginPage baseUrl={API_BASE_URL} onSuccess={handleLoginSuccess} />;
  }

  return (
    <div className="app-layout">
      <Sidebar
        activeTab={activeTab}
        adminEmail={session.email}
        onSelectTab={(tab) => { if (tab !== "activities") setDrillUserId(null); setActiveTab(tab); }}
        onLogout={() => void handleLogout()}
      />
      <main className="main-content">
        <ActiveView
          tab={activeTab} api={api} adminEmail={session.email} drillUserId={drillUserId}
          notify={notify}
          onDrillUser={(uid) => { setDrillUserId(uid); setActiveTab("activities"); }}
          onClearDrillUser={() => setDrillUserId(null)}
        />
      </main>
      <ToastContainer toasts={toasts} onDismiss={dismiss} />
    </div>
  );
}
