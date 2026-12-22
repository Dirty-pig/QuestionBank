package com.extr.file.util;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.poi.hssf.usermodel.HSSFCell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.hssf.usermodel.HSSFRow;
import org.apache.poi.hssf.usermodel.HSSFSheet;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

public class ExcelUtil {

	public static Log log = LogFactory.getLog(ExcelUtil.class);
	
	public static List<Map<String,String>> ExcelToList(String filePath) throws Exception{
		return ExcelToList(filePath, 1);
	}

	public static List<String> readTitleList(String filePath) throws Exception{
		List<String> titleList = new ArrayList<String>();
		String filetype = filePath.substring(filePath.lastIndexOf(".") + 1);
		FileInputStream fi = null;
		try {
			fi = new FileInputStream(filePath);
		} catch (FileNotFoundException e1) {
			e1.printStackTrace();
		}
		if(fi == null)
			throw new Exception("文件不存在");
		try{
			if("xls".equals(filetype.toLowerCase())){
				HSSFWorkbook wookbook = new HSSFWorkbook(fi);
				HSSFSheet sheet = wookbook.getSheet("Sheet1");
				HSSFRow title = sheet.getRow(0);
				if(title != null){
					int cells = title.getPhysicalNumberOfCells();
					for (int j = 0; j < cells; j++){
						HSSFCell cell = title.getCell(j);
						titleList.add(cell == null ? "" : cell.getStringCellValue().trim());
					}
				}
			}else if("xlsx".equals(filetype.toLowerCase())){
				XSSFWorkbook wookbook = new XSSFWorkbook(fi);
				XSSFSheet sheet = wookbook.getSheet("Sheet1");
				XSSFRow title = sheet.getRow(0);
				if(title != null){
					int cells = title.getPhysicalNumberOfCells();
					for (int j = 0; j < cells; j++){
						XSSFCell cell = title.getCell(j);
						titleList.add(cell == null ? "" : cell.getStringCellValue().trim());
					}
				}
			}
		} finally{
			fi.close();
		}
		return titleList;
	}
	
	public static final String ROW_NUMBER = "__excelRow";

    public static List<Map<String,String>> ExcelToList(String filePath, int firstDataRowIndex) throws Exception {
        List<Map<String,String>> result = new ArrayList<>();
        try (var input = new FileInputStream(filePath);
             var workbook = org.apache.poi.ss.usermodel.WorkbookFactory.create(input)) {
            var sheet = workbook.getSheet("Sheet1");
            if (sheet == null || sheet.getRow(0) == null) throw new IllegalArgumentException("旧版模板缺少 Sheet1 表头");
            var header = sheet.getRow(0);
            var formatter = new org.apache.poi.ss.usermodel.DataFormatter();
            for (var row : sheet) {
                if (row.getRowNum() < firstDataRowIndex) continue;
                Map<String,String> cells = new TreeMap<>();
                for (var column : header) {
                    var cell = row.getCell(column.getColumnIndex());
                    String value = cell == null || cell.getCellType() == CellType.FORMULA
                            ? "" : formatter.formatCellValue(cell).strip();
                    cells.put(formatter.formatCellValue(column).strip(), value);
                }
                if (cells.values().stream().allMatch(String::isBlank)) continue;
                cells.put(ROW_NUMBER, Integer.toString(row.getRowNum()+1));
                result.add(cells);
            }
        }
        return result;
    }

    public static boolean isBlankRow(HSSFRow row, int index, int rowCount){
		if(row == null)
			return true;
		for(int i=index; i < rowCount; i++){
			if(row.getCell(i) != null && 
					!"".equals(row.getCell(i).getStringCellValue().trim())){
				return false;
			}
		}
		return true;
	}
	
	public static boolean isBlankRow(XSSFRow row, int index, int rowCount){
		if(row == null)
			return true;
		for(int i=index; i < rowCount; i++){
			if(row.getCell(i) != null && 
					!"".equals(row.getCell(i).toString().trim())){
				return false;
			}
		}
		return true;
	}
}
