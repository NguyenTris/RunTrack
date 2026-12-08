import { buildCsvContent, type CsvColumn } from "../../core/csvExport";

export function downloadCsvFile<T>(filename: string, rows: T[], columns: CsvColumn<T>[]): void {
  const csv = buildCsvContent(rows, columns);
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8;" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}
