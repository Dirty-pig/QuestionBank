package com.extr.service;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Values and parsing rules used by the question workbook and form. */
public final class ArmQuestionStandard {
    public static final List<String> TYPES = List.of("简答题", "选择题", "填空题");
    public static final List<String> DIFFICULTIES = List.of("简单", "中等", "困难");
    public static final List<String> LEVEL_1 = List.of("通识", "ARM", "服务器", "工业", "信创", "HG_WS");
    public static final List<String> LEVEL_2 = List.of("电子基础知识", "行业基础知识", "知识拓展", "工作流程/方法", "电路设计", "测试");
    public static final List<String> STAGES = List.of("两周", "一个月", "两个月", "三个月", "半年", "一年", "两年", "三年及以上");
    public static final List<String> STATUSES = List.of("可导入", "待补充", "不导入");
    private static final Pattern OPTION = Pattern.compile("(?m)^\\s*([A-Z])[.．、)]\\s*(.+?)\\s*$");
    private static final Pattern ANSWER_PREFIX = Pattern.compile("^(?:答案|正确答案)\\s*[:：]\\s*");
    private static final Pattern ANALYSIS_LINE = Pattern.compile("(?m)^\\h*解析\\h*[:：]\\h*");
    private static final Pattern INLINE_ANALYSIS = Pattern.compile("(?s)(?:^|\\s)解析\\s*[:：]\\s*(?=.+$)");
    private static final Pattern BLANK = Pattern.compile("（\\h*）|_{2,}");

    private ArmQuestionStandard() { }

    public static Map<String, String> parseOptions(String stem) {
        Map<String, String> options = new LinkedHashMap<>();
        Matcher matcher = OPTION.matcher(stem == null ? "" : stem);
        while (matcher.find()) options.put(matcher.group(1), matcher.group(2).trim());
        return options;
    }

    public static String choiceStem(String stem) {
        Matcher matcher = OPTION.matcher(stem == null ? "" : stem);
        return matcher.find() ? stem.substring(0, matcher.start()).trim() : stem.trim();
    }

    public static String choiceAnswer(String raw, Map<String, String> options) {
        return validateChoiceAnswer(parseAnswer(raw).answer(), options);
    }

    static String validateChoiceAnswer(String answer, Map<String, String> options) {
        String text = answer.replaceAll("[、,，\\s]", "").toUpperCase();
        if (!text.matches("[A-Z]+") || text.chars().distinct().count() != text.length())
            throw new IllegalArgumentException("选择题答案须为不重复的选项字母，如 B 或 答案：AC");
        for (char letter : text.toCharArray())
            if (!options.containsKey(String.valueOf(letter)))
                throw new IllegalArgumentException("选择题答案包含题干中不存在的选项 " + letter);
        return text;
    }

    static ParsedAnswer parseAnswer(String raw) {
        String value = raw == null ? "" : raw.trim();
        Matcher marker = ANALYSIS_LINE.matcher(value);
        if (!marker.find()) {
            marker = INLINE_ANALYSIS.matcher(value);
            if (!marker.find()) {
                return new ParsedAnswer(ANSWER_PREFIX.matcher(value).replaceFirst("").trim(), "");
            }
        }
        String answer = ANSWER_PREFIX.matcher(value.substring(0, marker.start()).trim()).replaceFirst("").trim();
        return new ParsedAnswer(answer, value.substring(marker.end()).trim());
    }

    record ParsedAnswer(String answer, String analysis) {}

    public static int blankCount(String stem) {
        int count = 0;
        Matcher matcher = BLANK.matcher(stem == null ? "" : stem);
        while (matcher.find()) count++;
        return count;
    }

    public static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
