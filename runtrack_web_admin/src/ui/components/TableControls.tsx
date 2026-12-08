import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Trash2 } from "lucide-react";
import { formatNumber } from "../../core/formatters";
import type { SortOrder } from "../../core/types";

export function BulkActionBar({
  count,
  label,
  onBulkDelete,
}: {
  count: number;
  label: string;
  onBulkDelete: () => void;
}) {
  if (count <= 0) return null;
  return (
    <div className="bulk-bar">
      <span>Đã chọn <strong>{count}</strong> {label}</span>
      <button type="button" className="btn btn-sm btn-danger" onClick={onBulkDelete}>
        <Trash2 size={14} /> Xóa hàng loạt
      </button>
    </div>
  );
}

interface PaginationBarProps {
  page: number;
  totalPages: number;
  total: number;
  limit: number;
  onPageChange: (nextPage: number) => void;
  onLimitChange: (nextLimit: number) => void;
}

export function PaginationBar({
  page, totalPages, total, limit, onPageChange, onLimitChange,
}: PaginationBarProps) {
  const from = total === 0 ? 0 : (page - 1) * limit + 1;
  const to = Math.min(total, page * limit);
  return (
    <div className="pagination-bar">
      <div className="muted tabular-nums">
        Hiển thị <strong>{formatNumber(from)}–{formatNumber(to)}</strong> /{" "}
        <strong>{formatNumber(total)}</strong> bản ghi
      </div>
      <div className="pagination-controls">
        <label className="page-size-label">
          <span>Số dòng:</span>
          <select
            className="form-select page-size-select"
            value={limit}
            onChange={(e) => onLimitChange(Number(e.target.value))}
          >
            <option value={10}>10</option>
            <option value={20}>20</option>
            <option value={50}>50</option>
          </select>
        </label>
        <button type="button" className="btn btn-sm" disabled={page <= 1} onClick={() => onPageChange(page - 1)}>
          <ChevronLeft size={14} /> Trước
        </button>
        <span className="page-indicator tabular-nums">
          Trang {page} / {Math.max(1, totalPages)}
        </span>
        <button type="button" className="btn btn-sm" disabled={page >= totalPages} onClick={() => onPageChange(page + 1)}>
          Sau <ChevronRight size={14} />
        </button>
      </div>
    </div>
  );
}

export function SortableHeader<K extends string>({
  label,
  field,
  activeField,
  order,
  onSort,
}: {
  label: string;
  field: K;
  activeField: K;
  order: SortOrder;
  onSort: (field: K) => void;
}) {
  const isActive = activeField === field;
  return (
    <th>
      <button type="button" className="sort-btn" onClick={() => onSort(field)}>
        <span>{label}</span>
        {!isActive ? (
          <ArrowUpDown size={13} className="muted" />
        ) : order === "asc" ? (
          <ArrowUp size={13} className="sort-active-icon" />
        ) : (
          <ArrowDown size={13} className="sort-active-icon" />
        )}
      </button>
    </th>
  );
}
