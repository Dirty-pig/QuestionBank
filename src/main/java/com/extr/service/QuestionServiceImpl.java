package com.extr.service;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.extr.controller.domain.QuestionFilter;
import com.extr.controller.domain.QuestionImproveResult;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.question.AnswerStage;
import com.extr.domain.question.Field;
import com.extr.domain.question.KnowledgePoint;
import com.extr.domain.question.Question;
import com.extr.domain.question.QuestionAnswerStage;
import com.extr.domain.question.QuestionContent;
import com.extr.domain.question.QuestionStruts;
import com.extr.domain.question.QuestionType;
import com.extr.domain.question.UserQuestionHistory;
import com.extr.file.util.ExcelUtil;
import com.extr.file.util.ArmExcelReader;
import com.extr.persistence.QuestionMapper;
import com.extr.service.QuestionDuplicateCheck.*;
import org.springframework.transaction.annotation.Isolation;
import com.extr.util.Page;
import com.extr.util.xml.Object2Xml;

/**
 * @author Ocelot
 * @date 2014年6月8日 下午8:21:13
 */
@Service("questionService")
public class QuestionServiceImpl implements QuestionService {

	@Autowired
	private QuestionMapper questionMapper;

	@Autowired
	private QuestionCatalogService questionCatalog;

	@Autowired
	private com.extr.file.TemplateQuestionImages templateImages;

	@Autowired
	private QuestionEditService questionEditor;

	@Autowired
	private QuestionDuplicateCheck duplicateCheck;

	@Override
	public List<Field> getAllField(Page<Field> page) {
		return questionMapper.getAllField(page);
	}

	@Override
	public List<KnowledgePoint> getKnowledgePointByFieldId(int FieldId,
			Page<KnowledgePoint> page) {
		return questionMapper.getKnowledgePointByFieldId(FieldId, page);
	}

	@Override
	public List<Question> getQuestionList(Page<Question> pageModel,
			QuestionFilter qf) {
		return questionMapper.getQuestionList(qf, pageModel);
	}

	@Override
	public List<QuestionType> getQuestionTypeList() {
		return questionMapper.getQuestionTypeList();
	}

	@Override
	public Question getQuestionByQuestionId(int questionId) {
		// TODO Auto-generated method stub
		return questionMapper.getQuestionByQuestionId(questionId);
	}

	@Override
	public List<KnowledgePoint> getQuestionKnowledgePointListByQuestionId(
			int questionId) {
		// TODO Auto-generated method stub
		return questionMapper
				.getQuestionKnowledgePointListByQuestionId(questionId);
	}

	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Review addQuestion(Question question, String reviewToken) {
		if (question.getQuestionContent() == null)
			throw new IllegalArgumentException("请填写试题内容");
		if (question.getPointList() == null) question.setPointList(List.of());
		prepareQuestion(question);
		duplicateCheck.lockWriters();
		Review review = duplicateCheck.inspect(List.of(new Row(0,question,null)), "manual:" + question.getCreator());
		if ((!review.matches().isEmpty() || reviewToken != null) && !review.token().equals(reviewToken))
			return review;
		insertPrepared(question);
		return null;
	}

	private void prepareQuestion(Question question) {
		validateArmCategories(question);
		if (question.getCategoryL1() != null && !question.getCategoryL1().isBlank())
			question.setFieldId(resolveArmField(question.getCategoryL1()));
		if (question.getFieldId() > 0) {
			if (question.getCategoryL2() == null || question.getCategoryL2().isBlank())
				throw new IllegalArgumentException("请选择二级分类");
			question.setPointList(List.of(resolveArmPoint(question.getFieldId(), question.getCategoryL2())));
		}
		if (question.getStageName() != null && !question.getStageName().isBlank())
			question.setAnswerStageId(resolveArmStage(question.getStageName(), question.getAnswerStageCreator()));
		// 统一答案长度约束（添加页/导入页同源，均经此方法，保证 7 种题型规则一致）
		String answer = question.getAnswer();
		int typeId = question.getQuestion_type_id();
		int maxLen;
		switch (typeId) {
			case 5:  maxLen = 2000; break;  // 简答
			case 6:  maxLen = 2000; break;  // 论述
			case 7:  maxLen = 2000; break;  // 分析
			default: maxLen = 255;  break;  // 单选/多选/判断/填空
		}
		if (answer != null && answer.length() > maxLen) {
			throw new IllegalArgumentException("参考答案过长：题型" + typeId + "最多 " + maxLen + " 个字符");
		}
	}

	private void insertPrepared(Question question) {
		try {
			questionMapper.insertQuestion(question);
			for (Integer i : question.getPointList()) {
				questionMapper.addQuestionKnowledgePoint(question.getId(), i);
			}
			if (question.getAnswerStageId() != 0) {
				QuestionAnswerStage questionAnswerStage = new QuestionAnswerStage();
				questionAnswerStage.setQuestionId(question.getId());
				questionAnswerStage.setStageId(question.getAnswerStageId());
				questionAnswerStage.setCreator(question.getAnswerStageCreator());
				questionMapper.addQuestionAnswerStage(questionAnswerStage);
			}
		} catch (Exception e) {
			throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	@Transactional
	public void deleteQuestionByQuestionId(int questionId) {
		// TODO Auto-generated method stub
		try {
			questionMapper.deleteQuestionPointByQuestionId(questionId);
			questionMapper.deleteQuestionByQuestionId(questionId);
		} catch (Exception e) {
			// TODO Auto-generated catch block
			throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	public HashMap<Integer, HashMap<Integer, List<QuestionStruts>>> getQuestionStrutsMap(
			List<Integer> idList) {
		// TODO Auto-generated method stub
		HashMap<Integer, HashMap<Integer, List<QuestionStruts>>> hm = new HashMap<Integer, HashMap<Integer, List<QuestionStruts>>>();
		List<QuestionStruts> questionList = questionMapper
				.getQuestionListByPointId(idList);
		for (QuestionStruts q : questionList) {
			HashMap<Integer, List<QuestionStruts>> hashmap = new HashMap<Integer, List<QuestionStruts>>();
			List<QuestionStruts> ql = new ArrayList<QuestionStruts>();
			if (hm.containsKey(q.getPointId()))
				hashmap = hm.get(q.getPointId());
			if (hashmap.containsKey(q.getQuestionTypeId()))
				ql = hashmap.get(q.getQuestionTypeId());
			ql.add(q);
			hashmap.put(q.getQuestionTypeId(), ql);
			hm.put(q.getPointId(), hashmap);
		}
		return hm;
	}

	@Override
	public KnowledgePoint getKnowledgePointByName(String pointName,
			String fieldName) {
		// TODO Auto-generated method stub
		return questionMapper.getKnowledgePointByName(pointName, fieldName);
	}

	@Override
	public void addUserQuestionHistory(UserQuestionHistory userQuestionHistory)
			throws Exception {
		// TODO Auto-generated method stub
		if (userQuestionHistory.getHistory() == null)
			throw new Exception("不能插入空的历史记录");

		String histStr = Object2Xml.toXml(userQuestionHistory.getHistory());
		userQuestionHistory.setHistoryStr(histStr);
		questionMapper.addUserQuestionHistory(userQuestionHistory);
	}

	@Override
	public UserQuestionHistory getUserQuestionHistoryByUserId(int userId) {
		// TODO Auto-generated method stub
		UserQuestionHistory uh = questionMapper
				.getUserQuestionHistoryByUserId(userId);
		if (uh != null) {
			uh.setHistory(Object2Xml.toBean(uh.getHistoryStr(), Map.class));
			PracticeGrading.reconcile(uh);
		}
		return uh;
	}

	@Override
	public void updateUserQuestionHistory(
			UserQuestionHistory userQuestionHistory) throws Exception {
		// TODO Auto-generated method stub
		if (userQuestionHistory.getHistory() == null)
			throw new Exception("不能插入空的历史记录");

		String histStr = Object2Xml.toXml(userQuestionHistory.getHistory());
		userQuestionHistory.setHistoryStr(histStr);
		questionMapper.updateUserQuestionHistory(userQuestionHistory);
	}

	@Override
	public List<QuestionQueryResult> getQuestionAnalysisListByPointIdAndTypeId(
			int typeId, int pointId) {
		// TODO Auto-generated method stub
		return questionMapper.getQuestionAnalysisListByPointIdAndTypeId(typeId,
				pointId);
	}

	@Override
	public List<QuestionQueryResult> getQuestionAnalysisListByAnswerStageIdAndTypeId(
			int typeId, int answerStageId) {
		return questionMapper.getQuestionAnalysisListByAnswerStageIdAndTypeId(
				typeId, answerStageId);
	}

	@Override
	public List<QuestionImproveResult> getQuestionImproveResultByQuestionPointIdList(
			List<Integer> questionPointIdList) {
		// TODO Auto-generated method stub
		return questionMapper
				.getQuestionImproveResultByQuestionPointIdList(questionPointIdList);
	}

	@Override
	public List<QuestionQueryResult> getQuestionQueryResultListByFieldIdList(
			List<Integer> fieldIdList, List<Integer> typeIdList, int limit) {
		// TODO Auto-generated method stub
		List<QuestionQueryResult> tmp = questionMapper
				.getQuestionAnalysisListByFieldIdList(fieldIdList, typeIdList);
		List<QuestionQueryResult> result = new ArrayList<QuestionQueryResult>();
		if (limit >= tmp.size())
			return tmp;
		Random random = new Random();
		Set<Integer> idSet = new HashSet<Integer>();
		while (idSet.size() < 20) {
			idSet.add(random.nextInt(tmp.size()));
		}
		Iterator<Integer> it = idSet.iterator();
		while (it.hasNext()) {
			result.add(tmp.get(it.next()));
		}
		return result;
	}

	@Transactional
	@Override
	public void updateQuestionPoint(Question question) {
		// TODO Auto-generated method stub
		try {
			questionMapper.deleteQuestionPointByQuestionId(question.getId());
			for (int id : question.getPointList()) {
				questionMapper.addQuestionKnowledgePoint(question.getId(), id);
			}
		} catch (Exception e) {
			e.printStackTrace();
			throw new RuntimeException(e.getClass().getName());
		}

	}

	@Override
	public void addField(Field field) {
		// TODO Auto-generated method stub
		questionMapper.addField(field);
	}

	@Override
	public void addKnowledgePoint(KnowledgePoint point) {
		// TODO Auto-generated method stub
		questionMapper.addKnowledgePoint(point);
	}

	@Override
	public void deleteFieldByIdList(List<Integer> idList) {
		// TODO Auto-generated method stub
		questionMapper.deleteFieldByIdList(idList);
	}

	@Override
	public void deleteKnowledgePointByIdList(List<Integer> idList) {
		// TODO Auto-generated method stub
		questionMapper.deleteKnowledgePointByIdList(idList);
	}
	
	@Override
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public Outcome uploadQuestions(ImportRequest request, String username, int userId, int fieldId, boolean legacy) {
		String filePath = com.extr.file.util.FileUploadUtil.resolveQuestionFile(request.filePath(), username).toString();
		List<Row> rows = readQuestions(filePath, userId, fieldId, request.importImages());
		if (rows.isEmpty()) throw new IllegalArgumentException("没有可导入的题目");
		boolean commit = legacy || request.token() != null;
		if (commit) duplicateCheck.lockWriters();
		Review review = duplicateCheck.inspect(rows, userId + ":" + fieldId + ":" + request.importImages() + ":" + filePath);
		if (!commit || (legacy ? !review.matches().isEmpty() : !review.token().equals(request.token())))
			return new Outcome(review,0,0);
		Map<Integer,String> picks = request.decisions() == null ? Map.of() : request.decisions();
		if (picks.size() != review.matches().size())
			throw new IllegalArgumentException("请先处理所有相似题目");
		for (Match match : review.matches()) {
			String decision = picks.get(match.incoming().row());
			if (!"add".equals(decision) && !"skip".equals(decision))
				throw new IllegalArgumentException("第" + match.incoming().row() + "行尚未确认");
		}
		int imported = 0;
		for (Row row : rows) {
			if ("skip".equals(picks.get(row.row()))) continue;
			Question question = row.question();
			try {
				if (row.image() != null) {
					question.getQuestionContent().setTitleImg(templateImages.storeForImport(row.image()));
					question.setContent(Object2Xml.toXml(question.getQuestionContent()));
				}
				insertPrepared(question);
				imported++;
			} catch (Exception error) {
				throw new IllegalArgumentException("第" + row.row() + "行保存失败，请核对内容后重试",error);
			}
		}
		return new Outcome(null,imported,rows.size()-imported);
	}

	private List<Row> readQuestions(String filePath, int userId, int fieldId, boolean importImages) {
		List<Row> result = new ArrayList<>();
		try {
			if (ArmExcelReader.isArmWorkbook(filePath)) {
				return readArmWorkbook(filePath, userId, importImages);
			}
		} catch (RuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new IllegalArgumentException("无法读取 Excel 文件：" + e.getMessage(), e);
		}
		if (fieldId <= 0) throw new IllegalArgumentException("旧版模板须指定归属分类；新模板直接使用一级分类");
		questionCatalog.requireField(fieldId);
		String fieldName = questionMapper.getAllField(null).stream().filter(f -> f.getFieldId() == fieldId)
				.map(Field::getFieldName).findFirst().orElseThrow(() -> new IllegalArgumentException("旧版模板须指定归属分类"));
		int index = 11;
		try {
			List<String> titleList = ExcelUtil.readTitleList(filePath);
			int firstDataRowIndex = resolveFirstDataRowIndex(titleList);
			index = firstDataRowIndex + 1;
			List<Map<String, String>> questionMapList = ExcelUtil
					.ExcelToList(filePath, firstDataRowIndex);
			for (Map<String, String> map : questionMapList) {
				index = Integer.parseInt(map.get(ExcelUtil.ROW_NUMBER));

				Question question = new Question();
				String title = map.get("题目");
				if (title == null || "".equals(title.trim())) {
					throw new RuntimeException("题目不能为空");
				}
				question.setName(title.length() > 10 ? title
						.substring(0, 10) + "..." : title);
				String typeStr = map.get("类型");
				if (typeStr == null || "".equals(typeStr.trim())) {
					throw new RuntimeException("类型不能为空");
				}
				if (typeStr.equals("单选题")
						|| typeStr.equals("单项选择题"))
					question.setQuestion_type_id(1);
				else if (typeStr.equals("多选题")
						|| typeStr.equals("多项选择题"))
					question.setQuestion_type_id(2);
				else if (typeStr.equals("判断题"))
					question.setQuestion_type_id(3);
				else if (typeStr.equals("填空题"))
					question.setQuestion_type_id(4);
				else if (typeStr.equals("简答题"))
					question.setQuestion_type_id(5);
				else if (typeStr.equals("论述题"))
					question.setQuestion_type_id(6);
				else if (typeStr.equals("分析题"))
					question.setQuestion_type_id(7);
				else {
					throw new RuntimeException("类型不合法：" + typeStr);
				}

				question.setAnalysis(map.get("解析"));
				String rawAnswer = map.get("答案");
				question.setAnswer(rawAnswer);
				if (question.getQuestion_type_id() == 3) {
					// 判断题答案统一归一为 正确/错误（兼容模板里的 T/F、对/错 及添加页的 正确/错误）
					if ("对".equals(rawAnswer) || "T".equalsIgnoreCase(rawAnswer)
							|| "正确".equals(rawAnswer)) {
						question.setAnswer("正确");
					} else if ("错".equals(rawAnswer) || "F".equalsIgnoreCase(rawAnswer)
							|| "错误".equals(rawAnswer)) {
						question.setAnswer("错误");
					}
				}

				String knowledgeName = map.get("知识类");
				if (knowledgeName == null || "".equals(knowledgeName.trim())) {
					throw new RuntimeException("知识类不能为空");
				}
				question.setCategoryL1(fieldName);
				question.setCategoryL2(knowledgeName.strip());
				question.setReferenceName(map.get("出处"));
				question.setExamingPoint(map.get("考点"));
				question.setKeyword(map.get("关键点"));
				String answerStageName = map.get("答题人阶段");
				if (answerStageName == null || "".equals(answerStageName.trim())) {
					throw new RuntimeException("答题人阶段不能为空");
				}
				question.setAnswerStageCreator(userId);
				String pointsStr = map.get("分值");
				question.setPoints(pointsStr == null || "".equals(pointsStr.trim()) ? 0f
						: Float.parseFloat(pointsStr));
				String difficultyStr = map.get("难度");
				question.setDifficulty(difficultyStr == null
						|| "".equals(difficultyStr.trim()) ? 0f : Float
						.parseFloat(difficultyStr));
				QuestionContent qc = new QuestionContent();

				Iterator<String> it = map.keySet().iterator();
				List<String> keyStr = new ArrayList<String>();
				while (it.hasNext()) {
					String key = it.next();
					if (key.contains("选项"))
						keyStr.add(key.replace("选项", ""));
				}

				Collections.sort(keyStr);
				LinkedHashMap<String, String> choiceList = new LinkedHashMap<String, String>();
				for (int i = 0; i < keyStr.size(); i++) {
					if (!map.get("选项" + keyStr.get(i)).trim().equals(""))
						choiceList.put(keyStr.get(i),
								map.get("选项" + keyStr.get(i)));
				}
				if (question.getQuestion_type_id() == 1
						|| question.getQuestion_type_id() == 2)
					qc.setChoiceList(choiceList);
				qc.setTitle(map.get("题目"));
				String xmlStr = Object2Xml.toXml(qc);
				question.setContent(xmlStr);
				question.setCreator(String.valueOf(userId));
				question.setCreate_time(new java.util.Date());
				question.setQuestionContent(qc);
				question.setStageName(answerStageName.strip());
				prepareQuestion(question);
				result.add(new Row(index, question, null));
			}
			return result;
		} catch (Exception e) {
				// TODO Auto-generated catch block
				
				String reason = e.getMessage();
				if (reason == null || "".equals(reason.trim())) {
					reason = "数据格式错误（" + e.getClass().getSimpleName() + "）";
				} else if (e instanceof NumberFormatException) {
					reason = "数字格式错误：分值/难度/选项等需填数字，当前无法解析";
				}
				throw new RuntimeException("第" + index + "行：" + reason);
			}
	}

	private List<Row> readArmWorkbook(String filePath, int userId, boolean importImages) throws Exception {
		List<Row> result = new ArrayList<>();
		List<ArmExcelReader.Item> rows = ArmExcelReader.read(filePath, importImages);
		for (ArmExcelReader.Item row : rows) {
			try {
				String status = row.get("题目状态");
				if (!status.isEmpty() && !ArmQuestionStandard.STATUSES.contains(status))
					throw new IllegalArgumentException("题目状态不在模板枚举中：" + status);
				if (!"可导入".equals(status)) continue;
				String stem = row.get("题干");
				String type = row.get("题型");
				ArmQuestionStandard.ParsedAnswer parsedAnswer = ArmQuestionStandard.parseAnswer(row.get("标准答案"));
				String answer = parsedAnswer.answer();
				if (stem.isBlank() || answer.isBlank()) throw new IllegalArgumentException("可导入题目必须填写题干和标准答案");
				if (!ArmQuestionStandard.TYPES.contains(type)) throw new IllegalArgumentException("不支持的题型：" + type);
				String l1 = row.get("一级分类"), l2 = row.get("二级分类"), stage = row.get("适用阶段");
				if (l1.isBlank() || l2.isBlank() || stage.isBlank())
					throw new IllegalArgumentException("可导入题目必须填写一级分类、二级分类和适用阶段");
				String difficulty = row.get("难度");

				if (!difficulty.isEmpty() && !ArmQuestionStandard.DIFFICULTIES.contains(difficulty)) throw new IllegalArgumentException("难度不在枚举中：" + difficulty);
				Question question = new Question();
				QuestionContent content = new QuestionContent();
				if ("选择题".equals(type)) {
					Map<String, String> parsed = ArmQuestionStandard.parseOptions(stem);
					if (parsed.size() < 2) throw new IllegalArgumentException("选择题至少需要两项独立成行的 A. / B. 选项");
					answer = ArmQuestionStandard.validateChoiceAnswer(answer, parsed);
					question.setQuestion_type_id(answer.length() == 1 ? 1 : 2);
					content.setTitle(ArmQuestionStandard.escapeHtml(ArmQuestionStandard.choiceStem(stem)));
					LinkedHashMap<String, String> safeOptions = new LinkedHashMap<>();
					parsed.forEach((key, value) -> safeOptions.put(key, ArmQuestionStandard.escapeHtml(value)));
					content.setChoiceList(safeOptions);
				} else if ("填空题".equals(type)) {
					int count = ArmQuestionStandard.blankCount(stem);
					if (count == 0 || answer.split("\\|", -1).length != count
							|| java.util.Arrays.stream(answer.split("\\|", -1)).anyMatch(String::isBlank))
						throw new IllegalArgumentException("填空题空位数与答案数不一致，请用（）标记空位");
					question.setQuestion_type_id(4);
					content.setTitle(ArmQuestionStandard.escapeHtml(stem));
				} else {
					question.setQuestion_type_id(5);
					content.setTitle(ArmQuestionStandard.escapeHtml(stem));
				}
				String plainTitle = "选择题".equals(type) ? ArmQuestionStandard.choiceStem(stem) : stem;
				question.setName(plainTitle.substring(0, Math.min(10, plainTitle.length())));
				question.setAnswer(answer);
				String analysis = row.get("解析");
				question.setAnalysis(analysis.isBlank() ? parsedAnswer.analysis() : analysis);
				if (row.titleImage() != null) {
					templateImages.validateForImport(row.titleImage());
					// Reserve the longest generated reference. Only accepted rows write image files.
					content.setTitleImg("files/question/imported/" + "0".repeat(36) + ".jpg");
				}
				question.setQuestionContent(content);
				String contentXml = Object2Xml.toXml(content);
				if (contentXml.codePointCount(0, contentXml.length()) > 2000)
					throw new IllegalArgumentException("题干、选项和图片引用合计超出存储长度，请缩短内容");
				question.setContent(contentXml);
				question.setCategoryL1(l1);
				question.setCategoryL2(l2);
				question.setCategoryL3(row.get("三级分类"));
				question.setAuthorName(row.get("出题人"));
				question.setSourceGroup(row.get("来源小组"));
				question.setScoreRule(null);
				question.setDifficulty(difficulty.isEmpty() ? 1 : ArmQuestionStandard.DIFFICULTIES.indexOf(difficulty) + 1);
                String value = row.values().containsKey("题目总分") ? row.get("题目总分")
                        : row.values().containsKey("分值") ? row.get("分值")
                        : row.values().containsKey("总分") ? row.get("总分") : row.get("评分规则");
                java.util.regex.Matcher total = java.util.regex.Pattern.compile("^(?:共|满分)?\\s*(\\d{1,10}(?:\\.0+)?)\\s*分?$").matcher(value);
                if (value.length() > 32 || !total.matches())
                    throw new IllegalArgumentException("题目总分须为 1 到 1000 的整数");
                var points = new java.math.BigDecimal(total.group(1));
                if (points.signum() <= 0 || points.compareTo(java.math.BigDecimal.valueOf(1000)) > 0)
                    throw new IllegalArgumentException("题目总分须为 1 到 1000 的整数");
                question.setPoints(points.intValueExact());
				question.setCreator(String.valueOf(userId));
				question.setStageName(stage);
				question.setAnswerStageCreator(userId);
				prepareQuestion(question);
				result.add(new Row(row.excelRow(), question, row.titleImage()));
			} catch (Exception e) {
				throw new IllegalArgumentException("第" + row.excelRow() + "行：" + e.getMessage(), e);
			}
		}
		if (result.isEmpty()) throw new IllegalArgumentException("没有标记为“可导入”的完整题目");
		return result;
	}

	private int resolveFirstDataRowIndex(List<String> titleList) {
		if (titleList != null && titleList.contains("所属知识类")) {
			return 1;
		}
		return 10;
	}

	@Override
	public Integer getMinFieldId() {
		// TODO Auto-generated method stub
		return questionMapper.getMinFieldId();
	}

	@Override
	public List<AnswerStage> getAnswerStageList(Page<AnswerStage> page) {
		return questionMapper.getAnswerStageList(page);
	}

	@Override
	public void addAnswerStage(AnswerStage answerStage) {
		questionMapper.addAnswerStage(answerStage);
	}

	@Override
	public void deleteAnswerStageByIdList(List<Integer> idList) {
		questionMapper.deleteAnswerStageByIdList(idList);
	}

	@Override
	public QuestionAnswerStage getQuestionAnswerStageByQuestionId(int questionId) {
		return questionMapper.getQuestionAnswerStageByQuestionId(questionId);
	}

	@Override
	@Transactional
	public void updateQuestionPointAndAnswerStage(Question question, int userId,
			int answerStageId) {
		questionEditor.lock(question.getId());
		validateArmCategories(question);
		if (question.getCategoryL1() != null && !question.getCategoryL1().isBlank())
			question.setFieldId(resolveArmField(question.getCategoryL1()));
		if (question.getFieldId() > 0) {
			if (question.getCategoryL2() == null || question.getCategoryL2().isBlank())
				throw new IllegalArgumentException("请选择二级分类");
			question.setPointList(List.of(resolveArmPoint(question.getFieldId(), question.getCategoryL2())));
		}
		if (question.getStageName() != null && !question.getStageName().isBlank())
			answerStageId = resolveArmStage(question.getStageName(), userId);
		try {
			questionMapper.deleteQuestionPointByQuestionId(question.getId());
			if (question.getCategoryL1() != null || question.getCategoryL2() != null
					|| question.getCategoryL3() != null) {
				questionMapper.updateQuestionArmCategories(question);
			}
			for (int id : question.getPointList()) {
				questionMapper.addQuestionKnowledgePoint(question.getId(), id);
			}

			questionMapper.deleteQuestionAnswerStageByQuestionId(question.getId());
			if (answerStageId != 0) {
				QuestionAnswerStage questionAnswerStage = new QuestionAnswerStage();
				questionAnswerStage.setQuestionId(question.getId());
				questionAnswerStage.setStageId(answerStageId);
				questionAnswerStage.setCreator(userId);
				questionMapper.addQuestionAnswerStage(questionAnswerStage);
			}
		} catch (Exception e) {
			e.printStackTrace();
			throw new RuntimeException(e.getClass().getName());
		}
		questionEditor.recordClassificationEdit(question.getId(), userId);
	}

	private int resolveArmPoint(int fieldId, String category) {
		return questionCatalog.requirePoint(fieldId, category);
	}

	private int resolveArmField(String category) {
		return questionCatalog.requireField(category);
	}

	private int resolveArmStage(String stageName, int userId) {
		return questionCatalog.requireStage(stageName);
	}

	private void validateArmCategories(Question question) {
		if (question.getCategoryL3() != null && question.getCategoryL3().length() > 255)
			throw new IllegalArgumentException("三级分类不能超过 255 字符");
	}

	@Override
	public List<QuestionImproveResult> getQuestionImproveResultByAnswerStageIdList(
			List<Integer> answerStageIdList) {
		return questionMapper
				.getQuestionImproveResultByAnswerStageIdList(answerStageIdList);
	}
}
