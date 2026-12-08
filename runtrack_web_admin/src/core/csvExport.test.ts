import { describe, expect, it } from "vitest";
import { buildCsvContent } from "./csvExport";
import { formatDateTime, formatGrowth, toDatetimeLocalValue } from "./formatters";

describe("buildCsvContent", () => {
  it("tạo chuỗi CSV có UTF-8 BOM và escape đúng dấu phẩy, ngoặc kép, xuống dòng", () => {
    const rows = [
      { id: 1, name: 'Nguyễn "A", Pro', note: "Dòng 1\nDòng 2" },
      { id: 2, name: "Trần B", note: null },
    ];
    const csv = buildCsvContent(rows, [
      { header: "ID", value: (r) => r.id },
      { header: "Tên", value: (r) => r.name },
      { header: "Ghi chú", value: (r) => r.note },
    ]);

    expect(csv.startsWith("\uFEFF")).toBe(true);
    const lines = csv.slice(1).split("\r\n");
    expect(lines[0]).toBe("ID,Tên,Ghi chú");
    expect(lines[1]).toBe('1,"Nguyễn ""A"", Pro","Dòng 1\nDòng 2"');
    expect(lines[2]).toBe("2,Trần B,");
  });
});

describe("formatGrowth, formatDateTime và toDatetimeLocalValue", () => {
  it("formatGrowth xử lý dương, âm, 0 và null", () => {
    expect(formatGrowth(25.45)).toBe("+25.4%");
    expect(formatGrowth(-10)).toBe("-10.0%");
    expect(formatGrowth(0)).toBe("0%");
    expect(formatGrowth(null)).toBe("Mới");
  });

  it("formatDateTime và toDatetimeLocalValue định dạng chuẩn thời gian", () => {
    expect(formatDateTime("2026-05-09T08:05:00")).toBe("09/05/2026 08:05");
    expect(formatDateTime(null)).toBe("—");
    expect(toDatetimeLocalValue("2026-05-09T08:05:00")).toBe("2026-05-09T08:05");
  });
});
