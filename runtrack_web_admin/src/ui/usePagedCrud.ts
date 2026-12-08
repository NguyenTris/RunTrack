import { useCallback, useEffect, useState } from "react";
import type { PaginatedResponse } from "../core/types";
import type { NotifyFn } from "./components/Toast";

export function usePagedCrud<T, Q, Id extends string | number>(
  fetcher: (query: Q) => Promise<PaginatedResponse<T>>,
  initialQuery: Q,
  notify?: NotifyFn
) {
  const [query, setQuery] = useState<Q>(initialQuery);
  const [pageData, setPageData] = useState<PaginatedResponse<T>>({
    items: [], total: 0, page: 1, limit: 20, total_pages: 1,
  });
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [selectedIds, setSelectedIds] = useState<Id[]>([]);

  const load = useCallback(async (nextQuery: Q) => {
    setLoading(true);
    setError("");
    try {
      const res = await fetcher(nextQuery);
      setPageData(res);
      setSelectedIds([]);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không thể tải dữ liệu");
    } finally {
      setLoading(false);
    }
  }, [fetcher]);

  useEffect(() => {
    void load(query);
  }, [load, query]);

  const runAction = useCallback(
    async (action: () => Promise<unknown>, successMsg: string, onDone?: () => void) => {
      setBusy(true);
      setError("");
      try {
        await action();
        onDone?.();
        notify?.(successMsg, "success");
        await load(query);
      } catch (err) {
        const msg = err instanceof Error ? err.message : "Thao tác thất bại";
        setError(msg);
        notify?.(msg, "error");
      } finally {
        setBusy(false);
      }
    },
    [load, notify, query]
  );

  return {
    query, setQuery, pageData, loading, busy, error, setError,
    selectedIds, setSelectedIds, reload: () => void load(query), runAction,
  };
}
