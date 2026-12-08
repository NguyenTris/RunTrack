import type {
  ActivitiesQueryParams,
  AdminActivityCreate,
  AdminActivityItem,
  AdminActivityUpdate,
  AdminClubMemberItem,
  AdminStatsResponse,
  AdminUserCreate,
  AdminUserItem,
  AdminUserUpdate,
  AuthTokenResponse,
  BulkDeleteResponse,
  ClubCreate,
  ClubResponse,
  ClubsQueryParams,
  ClubUpdate,
  MessageResponse,
  PaginatedResponse,
  StatsQueryParams,
  UsersQueryParams,
} from "./types";

export class ApiError extends Error {
  status: number;
  detail: string;

  constructor(status: number, detail: string) {
    super(detail);
    this.name = "ApiError";
    this.status = status;
    this.detail = detail;
  }
}

function normalizeBaseUrl(baseUrl: string): string {
  return baseUrl.replace(/\/+$/, "");
}

function buildQuery(params: Record<string, string | number | undefined>): string {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== "") {
      query.set(key, String(value));
    }
  }
  const encoded = query.toString();
  return encoded ? `?${encoded}` : "";
}

async function parseErrorDetail(res: Response): Promise<string> {
  try {
    const data = await res.json();
    if (typeof data?.detail === "string") {
      return data.detail;
    }
    if (Array.isArray(data?.detail) && data.detail.length > 0) {
      return data.detail
        .map((item: { msg?: string }) => item.msg ?? "Dữ liệu không hợp lệ")
        .join(", ");
    }
  } catch {
    return `Lỗi máy chủ (HTTP ${res.status})`;
  }
  return `Lỗi máy chủ (HTTP ${res.status})`;
}

async function requestJson<T>(
  url: string,
  method: string,
  token: string,
  body?: unknown
): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
  }
  const res = await fetch(url, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) {
    throw new ApiError(res.status, await parseErrorDetail(res));
  }
  return (await res.json()) as T;
}

export interface AdminApi {
  login: (email: string, password: string) => Promise<AuthTokenResponse>;
  logout: () => Promise<MessageResponse>;
  getStats: (params?: StatsQueryParams) => Promise<AdminStatsResponse>;
  getUsers: (params?: UsersQueryParams) => Promise<PaginatedResponse<AdminUserItem>>;
  createUser: (payload: AdminUserCreate) => Promise<AdminUserItem>;
  updateUser: (userId: number, payload: AdminUserUpdate) => Promise<AdminUserItem>;
  deleteUser: (userId: number) => Promise<MessageResponse>;
  bulkDeleteUsers: (ids: number[]) => Promise<BulkDeleteResponse>;
  getActivities: (params?: ActivitiesQueryParams) => Promise<PaginatedResponse<AdminActivityItem>>;
  createActivity: (payload: AdminActivityCreate) => Promise<AdminActivityItem>;
  updateActivity: (activityId: string, payload: AdminActivityUpdate) => Promise<AdminActivityItem>;
  deleteActivity: (activityId: string) => Promise<MessageResponse>;
  bulkDeleteActivities: (ids: string[]) => Promise<BulkDeleteResponse>;
  getClubs: (params?: ClubsQueryParams) => Promise<PaginatedResponse<ClubResponse>>;
  createClub: (payload: ClubCreate) => Promise<ClubResponse>;
  updateClub: (clubId: number, payload: ClubUpdate) => Promise<ClubResponse>;
  deleteClub: (clubId: number) => Promise<MessageResponse>;
  bulkDeleteClubs: (ids: number[]) => Promise<BulkDeleteResponse>;
  getClubMembers: (clubId: number) => Promise<AdminClubMemberItem[]>;
  addClubMember: (clubId: number, userId: number, role?: "member" | "admin") => Promise<AdminClubMemberItem>;
  removeClubMember: (clubId: number, userId: number) => Promise<MessageResponse>;
}

type JsonCaller = <T>(path: string, method?: string, body?: unknown) => Promise<T>;

function buildUsersEndpoints(call: JsonCaller) {
  return {
    getUsers: (params: UsersQueryParams = {}) =>
      call<PaginatedResponse<AdminUserItem>>(
        `/admin/users${buildQuery({
          q: params.q,
          role: params.role,
          sort_by: params.sort_by,
          order: params.order,
          page: params.page ?? 1,
          limit: params.limit ?? 20,
        })}`
      ),
    createUser: (payload: AdminUserCreate) => call<AdminUserItem>("/admin/users", "POST", payload),
    updateUser: (userId: number, payload: AdminUserUpdate) =>
      call<AdminUserItem>(`/admin/users/${userId}`, "PUT", payload),
    deleteUser: (userId: number) => call<MessageResponse>(`/admin/users/${userId}`, "DELETE"),
    bulkDeleteUsers: (ids: number[]) =>
      call<BulkDeleteResponse>("/admin/users/bulk-delete", "POST", { ids }),
  };
}

function buildActivitiesEndpoints(call: JsonCaller) {
  return {
    getActivities: (params: ActivitiesQueryParams = {}) =>
      call<PaginatedResponse<AdminActivityItem>>(
        `/admin/activities${buildQuery({
          q: params.q,
          user_id: params.user_id,
          from_date: params.from_date,
          to_date: params.to_date,
          min_distance_km: params.min_distance_km,
          max_distance_km: params.max_distance_km,
          sort_by: params.sort_by,
          order: params.order,
          page: params.page ?? 1,
          limit: params.limit ?? 20,
        })}`
      ),
    createActivity: (payload: AdminActivityCreate) =>
      call<AdminActivityItem>("/admin/activities", "POST", payload),
    updateActivity: (activityId: string, payload: AdminActivityUpdate) =>
      call<AdminActivityItem>(`/admin/activities/${activityId}`, "PUT", payload),
    deleteActivity: (activityId: string) =>
      call<MessageResponse>(`/admin/activities/${activityId}`, "DELETE"),
    bulkDeleteActivities: (ids: string[]) =>
      call<BulkDeleteResponse>("/admin/activities/bulk-delete", "POST", { ids }),
  };
}

function buildClubsEndpoints(call: JsonCaller) {
  return {
    getClubs: (params: ClubsQueryParams = {}) =>
      call<PaginatedResponse<ClubResponse>>(
        `/admin/clubs${buildQuery({
          q: params.q,
          sort_by: params.sort_by,
          order: params.order,
          page: params.page ?? 1,
          limit: params.limit ?? 20,
        })}`
      ),
    createClub: (payload: ClubCreate) => call<ClubResponse>("/admin/clubs", "POST", payload),
    updateClub: (clubId: number, payload: ClubUpdate) =>
      call<ClubResponse>(`/admin/clubs/${clubId}`, "PUT", payload),
    deleteClub: (clubId: number) => call<MessageResponse>(`/admin/clubs/${clubId}`, "DELETE"),
    bulkDeleteClubs: (ids: number[]) =>
      call<BulkDeleteResponse>("/admin/clubs/bulk-delete", "POST", { ids }),
    getClubMembers: (clubId: number) =>
      call<AdminClubMemberItem[]>(`/admin/clubs/${clubId}/members`),
    addClubMember: (clubId: number, userId: number, role: "member" | "admin" = "member") =>
      call<AdminClubMemberItem>(`/admin/clubs/${clubId}/members`, "POST", { user_id: userId, role }),
    removeClubMember: (clubId: number, userId: number) =>
      call<MessageResponse>(`/admin/clubs/${clubId}/members/${userId}`, "DELETE"),
  };
}

export function createAdminApi(baseUrl: string, token = ""): AdminApi {
  const root = normalizeBaseUrl(baseUrl);
  const call: JsonCaller = <T>(path: string, method = "GET", body?: unknown) =>
    requestJson<T>(`${root}${path}`, method, token, body);

  return {
    login: (email, password) => call("/auth/login", "POST", { email, password }),
    logout: () => call("/auth/logout", "POST"),
    getStats: (params = {}) =>
      call(
        `/admin/stats${buildQuery({
          days: params.days,
          from_date: params.from_date,
          to_date: params.to_date,
        })}`
      ),
    ...buildUsersEndpoints(call),
    ...buildActivitiesEndpoints(call),
    ...buildClubsEndpoints(call),
  };
}
