package com.extr.domain.question;

import java.io.Serializable;
import java.util.Date;
import java.util.List;
/**
 * 试题
 * @author 郭亚坤
 *
 */
public class Question implements Serializable {

	private static final long serialVersionUID = 6335675770371435246L;
	private int id;
	private String name;
	private String content;
	/**
	 * 试题考试时间
	 */
	private int duration;
	private float points;
	/**
	 * 试题可见性
	 */
	private boolean is_visible = true;
	private Date create_time;
	private String last_modify;
	private String answer;
	/**
	 * 班组ID
	 */
	private int group_id;
	/**
	 * 题型
	 */
	private int question_type_id;
	private int expose_times;
	private int right_times;
	private int wrong_times;
	private float difficulty;
	private String analysis;
	private QuestionContent questionContent;
	private String pointName;
	private String fieldName;
	private String questionTypeName;
	private List<Integer> pointList;
	private String referenceName;
	/**
	 * 创建者
	 */
	private String creator;
	private String creatorName;
	public String getCreatorName() { return creatorName; }
	public void setCreatorName(String value) { creatorName = value; }
	private String examingPoint;
	private String keyword;
	private int answerStageId;
	private int answerStageCreator;
	private int fieldId;
	private String stageName;
	public int getFieldId() { return fieldId; }
	public void setFieldId(int value) { fieldId = value; }
	public String getStageName() { return stageName; }
	public void setStageName(String value) { stageName = value; }
	private String categoryL1;
	private String categoryL2;
	private String categoryL3;
	private String authorName;
	private String sourceGroup;
	private String scoreRule;

	public String getCategoryL1() { return categoryL1; }
	public void setCategoryL1(String value) { categoryL1 = value; }
	public String getCategoryL2() { return categoryL2; }
	public void setCategoryL2(String value) { categoryL2 = value; }
	public String getCategoryL3() { return categoryL3; }
	public void setCategoryL3(String value) { categoryL3 = value; }
	public String getAuthorName() { return authorName; }
	public void setAuthorName(String value) { authorName = value; }
	public String getSourceGroup() { return sourceGroup; }
	public void setSourceGroup(String value) { sourceGroup = value; }
	public String getScoreRule() { return scoreRule; }
	public void setScoreRule(String value) { scoreRule = value; }

	public int getAnswerStageId() {
		return answerStageId;
	}
	public void setAnswerStageId(int answerStageId) {
		this.answerStageId = answerStageId;
	}
	public int getAnswerStageCreator() {
		return answerStageCreator;
	}
	public void setAnswerStageCreator(int answerStageCreator) {
		this.answerStageCreator = answerStageCreator;
	}
	public String getKeyword() {
		return keyword;
	}
	public void setKeyword(String keyword) {
		this.keyword = keyword;
	}
	public String getExamingPoint() {
		return examingPoint;
	}
	public void setExamingPoint(String examingPoint) {
		this.examingPoint = examingPoint;
	}
	public int getId() {
		return id;
	}
	public void setId(int id) {
		this.id = id;
	}
	public String getName() {
		return name;
	}
	public void setName(String name) {
		this.name = name;
	}
	public String getContent() {
		return content;
	}
	public void setContent(String content) {
		this.content = content;
	}
	public int getDuration() {
		return duration;
	}
	public void setDuration(int duration) {
		this.duration = duration;
	}
	public float getPoints() {
		return points;
	}
	public void setPoints(float points) {
		this.points = points;
	}
	public boolean isIs_visible() {
		return is_visible;
	}
	public void setIs_visible(boolean is_visible) {
		this.is_visible = is_visible;
	}
	public Date getCreate_time() {
		return create_time;
	}
	public void setCreate_time(Date create_time) {
		this.create_time = create_time;
	}
	public String getLast_modify() {
		return last_modify;
	}
	public void setLast_modify(String last_modify) {
		this.last_modify = last_modify;
	}
	public String getAnswer() {
		return answer;
	}
	public void setAnswer(String answer) {
		this.answer = answer;
	}
	public int getGroup_id() {
		return group_id;
	}
	public void setGroup_id(int group_id) {
		this.group_id = group_id;
	}
	public int getQuestion_type_id() {
		return question_type_id;
	}
	public void setQuestion_type_id(int question_type_id) {
		this.question_type_id = question_type_id;
	}
	public int getExpose_times() {
		return expose_times;
	}
	public void setExpose_times(int expose_times) {
		this.expose_times = expose_times;
	}
	public int getRight_times() {
		return right_times;
	}
	public void setRight_times(int right_times) {
		this.right_times = right_times;
	}
	public int getWrong_times() {
		return wrong_times;
	}
	public void setWrong_times(int wrong_times) {
		this.wrong_times = wrong_times;
	}
	public float getDifficulty() {
		return difficulty;
	}
	public void setDifficulty(float difficulty) {
		this.difficulty = difficulty;
	}
	public String getAnalysis() {
		return analysis;
	}
	public void setAnalysis(String analysis) {
		this.analysis = analysis;
	}
	public QuestionContent getQuestionContent() {
		return questionContent;
	}
	public void setQuestionContent(QuestionContent questionContent) {
		this.questionContent = questionContent;
	}
	public String getPointName() {
		return pointName;
	}
	public void setPointName(String pointName) {
		this.pointName = pointName;
	}
	public String getFieldName() {
		return fieldName;
	}
	public void setFieldName(String fieldName) {
		this.fieldName = fieldName;
	}
	public String getQuestionTypeName() {
		return questionTypeName;
	}
	public void setQuestionTypeName(String questionTypeName) {
		this.questionTypeName = questionTypeName;
	}
	public List<Integer> getPointList() {
		return pointList;
	}
	public void setPointList(List<Integer> pointList) {
		this.pointList = pointList;
	}
	public String getReferenceName() {
		return referenceName;
	}
	public void setReferenceName(String referenceName) {
		this.referenceName = referenceName;
	}
	public String getCreator() {
		return creator;
	}
	public void setCreator(String creator) {
		this.creator = creator;
	}
	
}
