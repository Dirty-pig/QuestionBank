package com.extr.file.util;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationConstraint;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.DefaultIndexedColorMap;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.extr.service.ArmQuestionStandard;
import com.extr.service.QuestionCatalogService;

/** Downloadable question workbook; the data sheet keeps its machine-readable first row. */
public final class ArmTemplate {
    private static final String[] HEADERS = {"题目序号", "题型", "题干", "标准答案", "解析", "题目总分", "难度",
            "一级分类", "二级分类", "三级分类", "适用阶段", "出题人", "来源小组", "题目状态", ArmExcelReader.IMAGE_HEADER};
    private static final int[] WIDTHS = {13, 14, 66, 47, 55, 22, 13, 16, 20, 19, 16, 17, 17, 15, 26};
    private static final Map<String, List<String>> DROPDOWNS = Map.of(
            "题型", ArmQuestionStandard.TYPES,
            "难度", ArmQuestionStandard.DIFFICULTIES,
            "一级分类", ArmQuestionStandard.LEVEL_1,
            "二级分类", ArmQuestionStandard.LEVEL_2,
            "适用阶段", ArmQuestionStandard.STAGES,
            "题目状态", ArmQuestionStandard.STATUSES);
    private ArmTemplate() { }

    public static byte[] create() throws Exception {
        return create(DROPDOWNS);
    }

    public static byte[] create(QuestionCatalogService.Catalog catalog) throws Exception {
        var dropdowns = new java.util.HashMap<>(DROPDOWNS);
        var enabledFields = catalog.fields().stream().filter(QuestionCatalogService.FieldOption::state).toList();
        dropdowns.put("一级分类", enabledFields.stream().map(QuestionCatalogService.FieldOption::fieldName).toList());
        dropdowns.put("二级分类", catalog.sharedPoints().stream()
                .filter(p -> p.state() == 1 && !p.stateConflict())
                .map(QuestionCatalogService.SharedPointOption::pointName).toList());
        dropdowns.put("适用阶段", catalog.stages().stream().filter(s -> s.state() == 1)
                .map(QuestionCatalogService.StageOption::stageName).toList());
        return create(dropdowns);
    }

    private static byte[] create(Map<String, List<String>> dropdowns) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle title = style(workbook, 15, true, 24, 48, 73, true, false);
            CellStyle subtitle = style(workbook, 10, false, 83, 102, 123, true, false);
            CellStyle header = style(workbook, 10, true, 255, 255, 255, true, false);
            CellStyle guideLabel = style(workbook, 10, true, 32, 65, 91, false, true);
            CellStyle guideBody = style(workbook, 10, false, 36, 50, 66, false, true);
            CellStyle input = style(workbook, 10, false, 40, 55, 71, false, true);
            CellStyle dropdown = style(workbook, 10, false, 32, 65, 91, false, true);
            fill(header, 32, 65, 91);
            fill(guideLabel, 231, 240, 248);
            fill(guideBody, 250, 252, 254);
            fill(input, 255, 255, 255);
            fill(dropdown, 236, 246, 252);
            for (CellStyle tableStyle : List.of(header, guideLabel, guideBody, input, dropdown)) {
                blackGrid(tableStyle);
            }

            Sheet guide = workbook.createSheet("填写说明");
            guide.setDisplayGridlines(false);
            guide.setColumnWidth(0, 20 * 256);
            guide.setColumnWidth(1, 65 * 256);
            guide.setColumnWidth(2, 52 * 256);
            guide.addMergedRegion(new CellRangeAddress(0, 0, 0, 2));
            guide.addMergedRegion(new CellRangeAddress(1, 1, 0, 2));
            Row titleRow = guide.createRow(0);
            titleRow.setHeightInPoints(35);
            put(titleRow, 0, "题目导入模板 · 填写说明", title);
            Row subtitleRow = guide.createRow(1);
            subtitleRow.setHeightInPoints(25);
            put(subtitleRow, 0, "在“题目数据”从第 2 行开始填写。核对后将 N 列设为“可导入”。", subtitle);
            Row guideHead = guide.createRow(3);
            guideHead.setHeightInPoints(27);
            put(guideHead, 0, "填写项目", header);
            put(guideHead, 1, "填写要求", header);
            put(guideHead, 2, "填写格式", header);
            String[][] notes = {
                    {"题目序号（A 列）", "选填。同一文件内的序号不能重复。", "文本"},
                    {"题型（B 列）", "必填。从下拉菜单选择题型。", "选择题 / 填空题 / 简答题"},
                    {"选择题", "将题干和选项放在 C 列同一单元格。每个选项单独一行，至少两个选项。D 列填写正确选项字母，多选时连写且不重复。", "选项以 A.、B. 等开头"},
                    {"填空题", "题干用全角括号（）或连续下划线标记空位。D 列按空位顺序填写答案。", "多个空的答案用 | 分隔"},
                    {"简答题", "C 列填写题干，D 列填写参考答案。", "可在 E 列填写解析"},
                    {"答案与解析合填", "D 列可以在答案后另起一行写解析。若 E 列也有内容，以 E 列为准。", "解析："},
                    {"题目总分（F 列）", "必填。填写 1 到 1000 的整数。", "数字"},
                    {"难度（G 列）", "选填，留空时按“简单”导入。", "简单 / 中等 / 困难"},
                    {"一级分类（H 列）", "必填。选择题库分组。", "由管理员配置"},
                    {"二级分类（I 列）", "必填。选择已启用的共享二级分类。", "由管理员配置"},
                    {"三级分类（J 列）", "选填，可填写更具体的知识点。", "文本"},
                    {"适用阶段（K 列）", "必填。选择适用成员阶段。", "由管理员配置"},
                    {"出题人（L 列）", "选填，填写作者署名。", "文本"},
                    {"来源小组（M 列）", "选填，填写题目来源。", "文本"},
                    {"题目状态（N 列）", "只有标记为“可导入”的行会导入，其余状态跳过。", "可导入"},
                    {"题干图片（O 列）", "选填。用“置于单元格上方”插入 PNG 或 JPEG，缩放至当前行 O 格内。每题限一张。", "PNG / JPEG"},
            };
            for (int r = 0; r < notes.length; r++) {
                Row row = guide.createRow(r + 4);
                row.setHeightInPoints(58);
                put(row, 0, notes[r][0], guideLabel);
                put(row, 1, notes[r][1], guideBody);
                put(row, 2, notes[r][2], guideBody);
            }
            int compatibilityIndex = notes.length + 5;
            Row compatibility = guide.createRow(compatibilityIndex);
            compatibility.setHeightInPoints(42);
            guide.addMergedRegion(new CellRangeAddress(compatibilityIndex, compatibilityIndex, 1, 2));
            put(compatibility, 0, "旧表兼容", guideLabel);
            put(compatibility, 1, "旧模板可继续按原表头导入。题干中的下划线空位及答案格内以“解析：”标记的内容仍可识别。", guideBody);
            put(compatibility, 2, "", guideBody);

            Sheet sheet = workbook.createSheet("题目数据");
            Sheet dropdownOptions = workbook.createSheet("目录选项");
            sheet.setDisplayGridlines(false);
            sheet.setDefaultRowHeightInPoints(27);
            Row columns = sheet.createRow(0);
            columns.setHeightInPoints(31);
            for (int c = 0; c < HEADERS.length; c++) {
                put(columns, c, HEADERS[c], header);
                sheet.setColumnWidth(c, WIDTHS[c] * 256);
                List<String> options = dropdowns.get(HEADERS[c]);
                if (options != null && !options.isEmpty()) addList(workbook, sheet, dropdownOptions, c, options);
            }
            for (int r = 1; r <= 51; r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < HEADERS.length; c++)
                    row.createCell(c).setCellStyle(dropdowns.containsKey(HEADERS[c]) ? dropdown : input);
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, 1000, 0, HEADERS.length-1));
            sheet.setFitToPage(true);
            sheet.getPrintSetup().setLandscape(true);
            sheet.getPrintSetup().setFitWidth((short) 1);
            sheet.getPrintSetup().setFitHeight((short) 0);
            workbook.setActiveSheet(workbook.getSheetIndex(sheet));
            workbook.setSelectedTab(workbook.getSheetIndex(sheet));
            workbook.setSheetHidden(workbook.getSheetIndex(dropdownOptions), true);
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private static CellStyle style(XSSFWorkbook book, int size, boolean bold, int red, int green, int blue,
            boolean centered, boolean wrap) {
        XSSFCellStyle style = book.createCellStyle();
        XSSFFont font = book.createFont();
        font.setFontName("Arial");
        font.setFontHeightInPoints((short) size);
        font.setBold(bold);
        font.setColor(new XSSFColor(new byte[] {(byte) red, (byte) green, (byte) blue},
                new DefaultIndexedColorMap()));
        style.setFont(font);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setAlignment(centered ? HorizontalAlignment.CENTER : HorizontalAlignment.LEFT);
        style.setWrapText(wrap);
        style.setBorderBottom(BorderStyle.HAIR);
        style.setBottomBorderColor(IndexedColors.GREY_25_PERCENT.getIndex());
        return style;
    }

    private static void fill(CellStyle style, int red, int green, int blue) {
        XSSFCellStyle xssf = (XSSFCellStyle) style;
        xssf.setFillForegroundColor(new XSSFColor(new byte[] {(byte) red, (byte) green, (byte) blue},
                new DefaultIndexedColorMap()));
        xssf.setFillPattern(FillPatternType.SOLID_FOREGROUND);
    }

    private static void blackGrid(CellStyle style) {
        short black = IndexedColors.BLACK.getIndex();
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setTopBorderColor(black);
        style.setBottomBorderColor(black);
        style.setLeftBorderColor(black);
        style.setRightBorderColor(black);
    }

    private static void put(Row row, int column, String value, CellStyle style) {
        var cell = row.createCell(column);
        if (!value.isEmpty()) cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    private static void addList(XSSFWorkbook workbook, Sheet sheet, Sheet options, int column, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            Row row = options.getRow(i);
            if (row == null) row = options.createRow(i);
            row.createCell(column).setCellValue(values.get(i));
        }
        String letter = org.apache.poi.ss.util.CellReference.convertNumToColString(column);
        var name = workbook.createName();
        name.setNameName("_questionCatalogColumn" + column);
        name.setRefersToFormula("'" + options.getSheetName() + "'!$" + letter + "$1:$" + letter + "$" + values.size());
        DataValidationHelper helper = sheet.getDataValidationHelper();
        DataValidationConstraint constraint = helper.createFormulaListConstraint(name.getNameName());
        DataValidation validation = helper.createValidation(constraint, new CellRangeAddressList(1, 1000, column, column));
        validation.setShowErrorBox(true);
        sheet.addValidationData(validation);
    }
}
