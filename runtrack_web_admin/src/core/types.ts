export type UserRole = "user" | "admin";
export type SortOrder = "asc" | "desc";
export type AdminTab = "dashboard" | "users" | "activities" | "clubs";

export interface AdminSession {
  token: string;
  email: string;
}

export interface AuthTokenResponse {
  access_token: string;
  token_type: string;
}

export interface MessageResponse {
  message: string;
}

export interface PaginatedResponse<T> {
  items: T[];
  total: number;
  page: number;
  limit: number;
  total_pages: number;
}

export interface BulkDeleteResponse {
  deleted_count: number;
  skipped_ids: Array<number | string>;
  message: string;
}

export interface AdminDailyStat {
  date: string;
  activities_count: number;
  distance_km: number;
  duration_seconds?: number;
  calories_burned?: number;
  active_users?: number;
}

export interface AdminTopRunner {
  user_id: number;
  full_name: string;
  email: string;
  total_distance_km: number;
  activities_count: number;
  total_duration_seconds: number;
  avg_pace_seconds: number;
  total_calories: number;
}

export interface AdminPeriodMetrics {
  active_users: number;
  activities_count: number;
  total_distance_km: number;
  total_duration_seconds: number;
  total_calories: number;
  avg_distance_km: number;
  weighted_avg_pace_seconds: number;
}

export interface AdminPeriodGrowth {
  active_users_pct: number | null;
  activities_pct: number | null;
  distance_pct: number | null;
  calories_pct: number | null;
}

export interface AdminStatsResponse {
  total_users: number;
  total_activities: number;
  total_distance_km: number;
  total_calories: number;
  total_clubs: number;
  period_start: string;
  period_end: string;
  period_days: number;
  period_metrics: AdminPeriodMetrics;
  previous_period_metrics: AdminPeriodMetrics;
  growth_pct: AdminPeriodGrowth;
  daily_stats: AdminDailyStat[];
  top_runners: AdminTopRunner[];
}

export interface StatsQueryParams {
  days?: number;
  from_date?: string;
  to_date?: string;
}

export interface AdminUserItem {
  id: number;
  email: string;
  full_name: string;
  role: UserRole;
  height_cm: number | null;
  weight_kg: number | null;
  weekly_goal_km: number;
  activities_count: number;
  total_distance_km: number;
  created_at: string | null;
}

export interface UsersQueryParams {
  q?: string;
  role?: "" | UserRole;
  sort_by?: "id" | "full_name" | "created_at" | "activities_count" | "total_distance_km";
  order?: SortOrder;
  page?: number;
  limit?: number;
}

export interface AdminUserCreate {
  email: string;
  password: string;
  full_name: string;
  role?: UserRole;
  height_cm?: number | null;
  weight_kg?: number | null;
  weekly_goal_km?: number;
}

export interface AdminUserUpdate {
  full_name?: string;
  role?: UserRole;
  height_cm?: number | null;
  weight_kg?: number | null;
  weekly_goal_km?: number;
  new_password?: string;
}

export interface AdminActivityItem {
  id: string;
  user_id: number;
  user_email: string;
  user_full_name: string;
  title: string;
  activity_type: string;
  distance_km: number;
  duration_seconds: number;
  avg_pace_seconds: number;
  calories_burned: number;
  avg_heart_rate: number | null;
  start_time: string;
}

export interface ActivitiesQueryParams {
  q?: string;
  user_id?: number;
  from_date?: string;
  to_date?: string;
  min_distance_km?: number;
  max_distance_km?: number;
  sort_by?: "start_time" | "distance_km" | "duration_seconds" | "avg_pace_seconds" | "calories_burned";
  order?: SortOrder;
  page?: number;
  limit?: number;
}

export interface AdminActivityCreate {
  user_id: number;
  title: string;
  activity_type?: string;
  distance_km: number;
  duration_seconds: number;
  avg_pace_seconds?: number | null;
  calories_burned?: number | null;
  avg_heart_rate?: number | null;
  start_time?: string | null;
}

export interface AdminActivityUpdate {
  title?: string;
  activity_type?: string;
  distance_km?: number;
  duration_seconds?: number;
  avg_pace_seconds?: number | null;
  calories_burned?: number | null;
  avg_heart_rate?: number | null;
  start_time?: string | null;
}

export interface ClubResponse {
  club_id: number;
  name: string;
  description: string;
  member_count: number;
  is_joined: boolean;
  created_at?: string | null;
}

export interface ClubsQueryParams {
  q?: string;
  sort_by?: "id" | "name" | "member_count" | "created_at";
  order?: SortOrder;
  page?: number;
  limit?: number;
}

export interface ClubCreate {
  name: string;
  description?: string;
}

export interface ClubUpdate {
  name?: string;
  description?: string;
}

export interface AdminClubMemberItem {
  user_id: number;
  email: string;
  full_name: string;
  role: "member" | "admin";
  joined_at: string | null;
}

export interface DailyStatsSummary {
  totalKm: number;
  totalRuns: number;
  maxKm: number;
}
