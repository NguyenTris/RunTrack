import { useCallback, useEffect, useState, type FormEvent } from "react";
import {
  Activity,
  Flame,
  Flag,
  Footprints,
  Gauge,
  RefreshCw,
  Route,
  UserCheck,
  Users,
} from "lucide-react";
import type { AdminApi } from "../core/apiClient";
import {
  formatDuration,
  formatGrowth,
  formatKm,
  formatNumber,
  formatPace,
  formatShortDate,
} from "../core/formatters";
import type { AdminStatsResponse, StatsQueryParams } from "../core/types";
import { ErrorBanner, LoadingState } from "./components/StatusViews";
import { DashboardCharts, TopRunnersTable } from "./DashboardCharts";

const PRESET_DAYS = [7, 30, 90] as const;

function GrowthBadge({ pct }: { pct: number | null }) {
  const cls =
    pct === null || pct > 0 ? "growth-up" : pct < 0 ? "growth-down" : "growth-flat";
  return <span className={`growth-badge ${cls}`}>{formatGrowth(pct)} so với kỳ trước</span>;
}

function AllTimeKpiGrid({ stats }: { stats: AdminStatsResponse }) {
  const items = [
    { label: "Tổng Users", value: formatNumber(stats.total_users), Icon: Users },
    { label: "Tổng Buổi chạy", value: formatNumber(stats.total_activities), Icon: Footprints },
    { label: "Tổng Quãng đường", value: formatKm(stats.total_distance_km), Icon: Route },
    { label: "Tổng Calories", value: `${formatNumber(stats.total_calories)} kcal`, Icon: Flame },
    { label: "Tổng Câu lạc bộ", value: formatNumber(stats.total_clubs), Icon: Flag },
  ];
  return (
    <div className="kpi-grid">
      {items.map(({ label, value, Icon }) => (
        <div key={label} className="kpi-card">
          <div className="kpi-top">
            <span>{label}</span>
            <Icon size={18} className="kpi-icon" />
          </div>
          <div className="kpi-value tabular-nums">{value}</div>
        </div>
      ))}
    </div>
  );
}

function PeriodKpiGrid({ stats }: { stats: AdminStatsResponse }) {
  const m = stats.period_metrics;
  const g = stats.growth_pct;
  const cards = [
    { label: "Runner hoạt động", value: formatNumber(m.active_users), pct: g.active_users_pct, Icon: UserCheck },
    { label: "Buổi chạy trong kỳ", value: formatNumber(m.activities_count), pct: g.activities_pct, Icon: Activity },
    { label: "Quãng đường trong kỳ", value: formatKm(m.total_distance_km), pct: g.distance_pct, Icon: Route, sub: `TB ${formatKm(m.avg_distance_km)}/buổi` },
    { label: "Calories trong kỳ", value: `${formatNumber(m.total_calories)} kcal`, pct: g.calories_pct, Icon: Flame },
    { label: "Pace TB có trọng số", value: formatPace(m.weighted_avg_pace_seconds), pct: undefined, Icon: Gauge, sub: `Tổng thời lượng: ${formatDuration(m.total_duration_seconds)}` },
  ];
  return (
    <div className="kpi-grid">
      {cards.map(({ label, value, pct, Icon, sub }) => (
        <div key={label} className="kpi-card">
          <div className="kpi-top">
            <span>{label}</span>
            <Icon size={18} className="kpi-icon" />
          </div>
          <div className="kpi-value tabular-nums">{value}</div>
          {pct !== undefined && <GrowthBadge pct={pct} />}
          {sub && <div className="muted" style={{ fontSize: 12, marginTop: 6 }}>{sub}</div>}
        </div>
      ))}
    </div>
  );
}

interface PeriodBarProps {
  activeDays: number | null;
  fromDate: string;
  toDate: string;
  onSelectPreset: (days: number) => void;
  onFromChange: (v: string) => void;
  onToChange: (v: string) => void;
  onApplyCustom: (e: FormEvent) => void;
}

function PeriodFilterBar(props: PeriodBarProps) {
  return (
    <div className="period-bar">
      {PRESET_DAYS.map((d) => (
        <button
          key={d}
          type="button"
          className={`period-pill ${props.activeDays === d ? "active" : ""}`}
          onClick={() => props.onSelectPreset(d)}
        >
          {d} ngày
        </button>
      ))}
      <form className="period-dates" onSubmit={props.onApplyCustom}>
        <input
          type="date"
          className="form-input date-input"
          aria-label="Từ ngày"
          value={props.fromDate}
          onChange={(e) => props.onFromChange(e.target.value)}
        />
        <span className="muted">→</span>
        <input
          type="date"
          className="form-input date-input"
          aria-label="Đến ngày"
          value={props.toDate}
          onChange={(e) => props.onToChange(e.target.value)}
        />
        <button type="submit" className="btn btn-sm">Áp dụng</button>
      </form>
    </div>
  );
}

function StatsContent({
  stats,
  onSelectRunner,
}: {
  stats: AdminStatsResponse;
  onSelectRunner: (userId: number) => void;
}) {
  return (
    <>
      <div className="stats-section-heading"><span>Toàn hệ thống (All-time)</span></div>
      <AllTimeKpiGrid stats={stats} />
      <div className="stats-section-heading">
        <span>
          Trong kỳ đã chọn ({formatShortDate(stats.period_start)} – {formatShortDate(stats.period_end)} •{" "}
          {stats.period_days} ngày)
        </span>
      </div>
      <PeriodKpiGrid stats={stats} />
      <DashboardCharts dailyStats={stats.daily_stats} periodDays={stats.period_days} />
      <TopRunnersTable runners={stats.top_runners} onSelectRunner={onSelectRunner} />
    </>
  );
}

function useStatsLoader(api: AdminApi) {
  const [stats, setStats] = useState<AdminStatsResponse | null>(null);
  const [query, setQuery] = useState<StatsQueryParams>({ days: 7 });
  const [activeDays, setActiveDays] = useState<number | null>(7);
  const [fromDate, setFromDate] = useState("");
  const [toDate, setToDate] = useState("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  const fetchStats = useCallback(async (params: StatsQueryParams) => {
    setLoading(true);
    setError("");
    try {
      const data = await api.getStats(params);
      setStats(data);
      setFromDate(data.period_start);
      setToDate(data.period_end);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không thể tải thống kê hệ thống");
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    void fetchStats(query);
  }, [fetchStats, query]);

  return {
    stats, query, setQuery, activeDays, setActiveDays,
    fromDate, setFromDate, toDate, setToDate, loading, error, setError, fetchStats,
  };
}

export function StatsDashboard({
  api,
  onSelectRunner,
}: {
  api: AdminApi;
  onSelectRunner: (userId: number) => void;
}) {
  const s = useStatsLoader(api);
  const onApplyCustom = (e: FormEvent) => {
    e.preventDefault();
    if (!s.fromDate || !s.toDate) {
      s.setError("Vui lòng chọn đầy đủ ngày bắt đầu và ngày kết thúc");
      return;
    }
    s.setActiveDays(null);
    s.setQuery({ from_date: s.fromDate, to_date: s.toDate });
  };

  return (
    <section>
      <div className="page-header">
        <div>
          <h1 className="page-title">Tổng quan hệ thống</h1>
          <p className="page-subtitle">Thống kê chính xác theo kỳ (múi giờ VN) và toàn hệ thống RunTrack</p>
        </div>
        <button type="button" className="btn" onClick={() => void s.fetchStats(s.query)} disabled={s.loading}>
          <RefreshCw size={15} /> Làm mới
        </button>
      </div>
      <PeriodFilterBar
        activeDays={s.activeDays} fromDate={s.fromDate} toDate={s.toDate}
        onSelectPreset={(d) => { s.setActiveDays(d); s.setQuery({ days: d }); }}
        onFromChange={s.setFromDate} onToChange={s.setToDate} onApplyCustom={onApplyCustom}
      />
      {s.error && <ErrorBanner message={s.error} onDismiss={() => s.setError("")} />}
      {s.loading && <LoadingState message="Đang tải thống kê tổng quan..." />}
      {!s.loading && s.stats && <StatsContent stats={s.stats} onSelectRunner={onSelectRunner} />}
    </section>
  );
}
