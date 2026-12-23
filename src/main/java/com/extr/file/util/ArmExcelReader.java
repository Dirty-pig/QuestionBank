package com.extr.file.util;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFSheet;

import com.extr.file.TemplateQuestionImages;

/** Reads the question layout without relying on the sheet name or a fixed data row. */
public final class ArmExcelReader {
    public static final String IMAGE_HEADER = "题干图片";
    private static final int MAX_IMAGES = 50;
    private static final int MAX_BATCH_IMAGE_BYTES = 20 * 1024 * 1024;

    public record Item(int excelRow, Map<String, String> values, byte[] titleImage) {
        public String get(String key) { return values.getOrDefault(key, ""); }
    }

    private ArmExcelReader() { }

    public static boolean isArmWorkbook(String filePath) throws Exception {
        try (Workbook workbook = WorkbookFactory.create(new File(filePath))) {
            return findSheet(workbook) != null;
        }
    }

    public static List<Item> read(String filePath, boolean importImages) throws Exception {
        try (Workbook workbook = WorkbookFactory.create(new File(filePath))) {
            Sheet sheet = findSheet(workbook);
            if (sheet == null) throw new IllegalArgumentException("未找到题目导入表头（题目序号、题型、题干、标准答案）");
            DataFormatter format = new DataFormatter();
            Map<String, Integer> columns = new HashMap<>();
            for (Cell cell : sheet.getRow(0)) {
                String name = format.formatCellValue(cell).trim();
                if (!name.isEmpty()) columns.put(name, cell.getColumnIndex());
            }
            List<Item> result = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            Set<Integer> importRows = new HashSet<>();
            for (Row row : sheet) {
                if (row.getRowNum() == 0) continue;
                int excelRow = row.getRowNum() + 1;
                Map<String, String> values = new HashMap<>();
                for (Map.Entry<String, Integer> column : columns.entrySet()) {
                    Cell cell = row.getCell(column.getValue());
                    values.put(column.getKey(), cell == null ? "" : format.formatCellValue(cell).trim());
                }
                String id = values.getOrDefault("题目序号", "");
                String stem = values.getOrDefault("题干", "");
                boolean importing = "可导入".equals(values.get("题目状态"));
                if (id.isEmpty() && stem.isEmpty() && !importing) continue;
                if (!id.isEmpty() && !ids.add(id)) throw rowError(excelRow, "题目序号重复：" + id);
                if (importing) importRows.add(excelRow);
                result.add(new Item(excelRow, values, null));
            }
            Integer imageColumn = columns.get(IMAGE_HEADER);
            if (!importImages || imageColumn == null) return result;
            Map<Integer, byte[]> pictures = readPictures(sheet, imageColumn, importRows);
            return result.stream().map(item -> {
                if (importRows.contains(item.excelRow()) && !item.get(IMAGE_HEADER).isEmpty()) {
                    throw rowError(item.excelRow(), "题干图片列只接受嵌入图片，请移除文字、链接或单元格内图片");
                }
                return new Item(item.excelRow(), item.values(), pictures.get(item.excelRow()));
            }).toList();
        }
    }

    private static Map<Integer, byte[]> readPictures(Sheet sheet, int column, Set<Integer> importRows) throws IOException {
        Map<Integer, byte[]> pictures = new HashMap<>();
        if (!(sheet instanceof XSSFSheet xlsx)) {
            throw new IllegalArgumentException("模板图片仅支持 .xlsx，旧版 .xls 可勾选仅导入文字");
        }
        var drawing = xlsx.getDrawingPatriarch();
        if (drawing == null) return pictures;

        long bytes = 0;
        for (var shape : drawing.getShapes()) {
            if (!(shape instanceof XSSFPicture picture)) continue;
            var anchor = picture.getClientAnchor();
            if (anchor == null)
                throw new IllegalArgumentException("检测到无法定位的图片，请将图片放在新版模板对应的题干图片格上方");
            int row = anchor.getRow1() + 1;
            if (!importRows.contains(row)) continue;
            boolean insideColumn = anchor.getCol1() == column
                    && (anchor.getCol2() == column || (anchor.getCol2() == column + 1 && anchor.getDx2() == 0));
            boolean insideRow = anchor.getRow2() == anchor.getRow1()
                    || (anchor.getRow2() == anchor.getRow1() + 1 && anchor.getDy2() == 0);
            if (!insideColumn || !insideRow)
                throw rowError(row, "图片必须完整放在本行题干图片格内");
            if (pictures.containsKey(row)) throw rowError(row, "每题最多一张题干图片");
            if (pictures.size() == MAX_IMAGES) throw rowError(row, "一批最多导入 50 张题干图片");
            var data = picture.getPictureData();
            if (data == null) throw rowError(row, "请嵌入本地图片，模板不读取外部图片链接");
            byte[] image;
            try (var in = data.getPackagePart().getInputStream()) {
                image = in.readNBytes(TemplateQuestionImages.MAX_INPUT_BYTES + 1);
            }
            if (image.length > TemplateQuestionImages.MAX_INPUT_BYTES)
                throw rowError(row, "单张图片不能超过 8 MB");
            bytes += image.length;
            if (bytes > MAX_BATCH_IMAGE_BYTES) throw rowError(row, "本批图片总大小不能超过 20 MB");
            pictures.put(row, image);
        }
        return pictures;
    }

    private static IllegalArgumentException rowError(int excelRow, String message) {
        return new IllegalArgumentException("第" + excelRow + "行：" + message);
    }

    private static Sheet findSheet(Workbook workbook) {
        DataFormatter format = new DataFormatter();
        for (Sheet sheet : workbook) {
            Row row = sheet.getRow(0);
            if (row == null) continue;
            Set<String> names = new HashSet<>();
            for (Cell cell : row) names.add(format.formatCellValue(cell).trim());
            if (names.containsAll(Set.of("题目序号", "题型", "题干", "标准答案"))) return sheet;
        }
        return null;
    }
}
