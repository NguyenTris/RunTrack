import {
  BarElement,
  CategoryScale,
  Chart as ChartJS,
  Filler,
  Legend,
  LineElement,
  LinearScale,
  PointElement,
  Tooltip,
  type ChartOptions,
} from "chart.js";
import { Bar, Line } from "react-chartjs-2";
import {
  formatKm,
  formatNumber,
  formatPace,
  formatShortDate,
  summarizeDailyStats,
} from "../core/formatters";
import type { AdminDailyStat, AdminTopRunner } from "../core/types";

ChartJS.register(
  CategoryScale,
  LinearScale,
  BarElement,
  PointElement,
  LineElement,
  Tooltip,
  Legend,
  Filler
);

const CHART_FONT_FAMILY = "'Be Vietnam Pro', -apple-system, BlinkMacSystemFont, sans-serif";

const BASE_OPTIONS: ChartOptions<"bar"> = {
  responsive: true,
  maintainAspectRatio: false,
  plugins: {
    legend: { display: false },
    tooltip: {
      backgroundColor: "#1F242C",
      borderColor: "#242933",
      borderWidth: 1,
      titleColor: "#F4F4F6",
      bodyColor: "#9CA3AF",
      padding: 10,
      cornerRadius: 8,
      titleFont: { family: CHART_FONT_FAMILY, weight: 600, size: 12 },
      bodyFont: { family: CHART_FONT_FAMILY, weight: 500, size: 12 },
    },
  },
  scales: {
    x: {
      ticks: { color: "#9CA3AF", font: { family: CHART_FONT_FAMILY, size: 11.5 } },
      grid: { color: "rgba(36, 41, 51, 0.75)" },
    },
    y: {
      beginAtZero: true,
      ticks: { color: "#9CA3AF", font: { family: CHART_FONT_FAMILY, size: 11.5 } },
      grid: { color: "rgba(36, 41, 51, 0.75)" },
    },
  },
};

function buildDistanceData(dailyStats: AdminDailyStat[]) {
  return {
    labels: dailyStats.map((d) => formatShortDate(d.date)),
    datasets: [
      {
        label: "Quãng đường (km)",
        data: dailyStats.map((d) => d.distance_km),
        backgroundColor: "rgba(252, 76, 2, 0.84)",
        hoverBackgroundColor: "#FC4C02",
        borderColor: "#FC4C02",
        borderWidth: 0,
        borderRadius: 6,
      },
    ],
  };
}

function buildRunsData(dailyStats: AdminDailyStat[]) {
  return {
    labels: dailyStats.map((d) => formatShortDate(d.date)),
    datasets: [
      {
        label: "Số buổi chạy",
        data: dailyStats.map((d) => d.activities_count),
        borderColor: "#38BDF8",
        backgroundColor: "rgba(56, 189, 248, 0.14)",
        pointBackgroundColor: "#38BDF8",
        pointBorderColor: "#181B20",
        pointBorderWidth: 2,
        fill: true,
        tension: 0.35,
        pointRadius: 3,
        pointHoverRadius: 5,
      },
    ],
  };
}

export function DashboardCharts({
  dailyStats,
  periodDays,
}: {
  dailyStats: AdminDailyStat[];
  periodDays: number;
}) {
  const summary = summarizeDailyStats(dailyStats);
  return (
    <div className="charts-grid">
      <div className="card">
        <div className="section-title">
          <span>Quãng đường theo ngày ({periodDays} ngày)</span>
          <span className="muted tabular-nums">Tổng: {formatKm(summary.totalKm)}</span>
        </div>
        <div className="chart-box">
          <Bar data={buildDistanceData(dailyStats)} options={BASE_OPTIONS} />
        </div>
      </div>
      <div className="card">
        <div className="section-title">
          <span>Số buổi chạy theo ngày ({periodDays} ngày)</span>
          <span className="muted tabular-nums">Tổng: {formatNumber(summary.totalRuns)} buổi</span>
        </div>
        <div className="chart-box">
          <Line data={buildRunsData(dailyStats)} options={BASE_OPTIONS as ChartOptions<"line">} />
        </div>
      </div>
    </div>
  );
}

function RunnerRow({
  runner,
  rank,
  topDistance,
  onSelectRunner,
}: {
  runner: AdminTopRunner;
  rank: number;
  topDistance: number;
  onSelectRunner: (userId: number) => void;
}) {
  const pct = Math.round((runner.total_distance_km / topDistance) * 100);
  return (
    <tr>
      <td style={{ fontWeight: 700, color: rank === 1 ? "var(--accent)" : undefined }}>#{rank}</td>
      <td>
        <button type="button" className="link-btn" onClick={() => onSelectRunner(runner.user_id)}>
          {runner.full_name}
        </button>
        <div className="muted">{runner.email}</div>
      </td>
      <td>{formatNumber(runner.activities_count)}</td>
      <td style={{ fontWeight: 600 }}>{formatKm(runner.total_distance_km)}</td>
      <td>{formatPace(runner.avg_pace_seconds)}</td>
      <td>{formatNumber(runner.total_calories)} kcal</td>
      <td>
        <div className="progress-track">
          <div className="progress-fill" style={{ width: `${pct}%` }} />
        </div>
      </td>
    </tr>
  );
}

export function TopRunnersTable({
  runners,
  onSelectRunner,
}: {
  runners: AdminTopRunner[];
  onSelectRunner: (userId: number) => void;
}) {
  const topDistance = Math.max(1, ...runners.map((r) => r.total_distance_km));
  return (
    <div className="card">
      <div className="section-title" style={{ marginBottom: 14 }}>
        <span>Bảng xếp hạng Top Runners trong kỳ</span>
        <span className="muted" style={{ fontSize: 12 }}>Bấm tên để xem buổi chạy</span>
      </div>
      {runners.length === 0 ? (
        <p className="muted">Chưa có buổi chạy nào trong khoảng thời gian đã chọn.</p>
      ) : (
        <div className="table-wrap" style={{ border: "none" }}>
          <table>
            <thead>
              <tr>
                <th>#</th>
                <th>Vận động viên</th>
                <th>Số buổi</th>
                <th>Quãng đường</th>
                <th>Pace TB</th>
                <th>Calories</th>
                <th style={{ width: "22%" }}>Tương đối</th>
              </tr>
            </thead>
            <tbody>
              {runners.map((r, i) => (
                <RunnerRow
                  key={r.user_id}
                  runner={r}
                  rank={i + 1}
                  topDistance={topDistance}
                  onSelectRunner={onSelectRunner}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
