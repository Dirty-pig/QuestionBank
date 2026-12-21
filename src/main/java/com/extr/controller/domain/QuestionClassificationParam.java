package com.extr.controller.domain;

import java.io.Serializable;

public class QuestionClassificationParam implements Serializable {

	private static final long serialVersionUID = -5531211798106072037L;

	private int pointId;
	private int answerStageId;
	private int fieldId;
	private String stageName;
	public int getFieldId() { return fieldId; }
	public void setFieldId(int value) { fieldId = value; }
	public String getStageName() { return stageName; }
	public void setStageName(String value) { stageName = value; }
	private String categoryL1;
	private String categoryL2;
	private String categoryL3;
	public String getCategoryL1() { return categoryL1; }
	public void setCategoryL1(String value) { categoryL1 = value; }
	public String getCategoryL2() { return categoryL2; }
	public void setCategoryL2(String value) { categoryL2 = value; }
	public String getCategoryL3() { return categoryL3; }
	public void setCategoryL3(String value) { categoryL3 = value; }

	public int getPointId() {
		return pointId;
	}

	public void setPointId(int pointId) {
		this.pointId = pointId;
	}

	public int getAnswerStageId() {
		return answerStageId;
	}

	public void setAnswerStageId(int answerStageId) {
		this.answerStageId = answerStageId;
	}
}
