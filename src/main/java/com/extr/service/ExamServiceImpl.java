package com.extr.service;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.exam.ExamHistory;
import com.extr.domain.exam.ExamPaper;
import com.extr.domain.exam.Paper;
import com.extr.domain.exam.PracticePaper;
import com.extr.domain.question.Question;
import com.extr.domain.question.QuestionStruts;
import com.extr.persistence.ExamMapper;
import com.extr.persistence.ExamPaperMapper;
import com.extr.persistence.QuestionMapper;
import com.extr.util.MyInterceptor;
import com.extr.util.Page;
import com.extr.util.xml.Object2Xml;

/**
 * @author Ocelot
 * @date 2014年6月8日 下午8:20:23
 */
@Service("examService")
public class ExamServiceImpl implements ExamService {

	@Autowired
    private ExamAudienceService audience;
	private static final Logger log = LoggerFactory.getLogger(ExamServiceImpl.class);
	@Autowired
	private QuestionMapper questionMapper;
	@Autowired
	private ExamPaperMapper examPaperMapper;
	@Autowired
	private ExamMapper examMapper;

    @Autowired private org.springframework.jdbc.core.JdbcTemplate db;
    @Autowired private ExamScoreService scores;

    private ExamPaper editableDraft(int id) {
        ExamPaper current = examPaperMapper.lockExamPaper(id);
        if (current == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "试卷不存在");
        if (current.getStatus() != 0
                || db.queryForObject("select count(*) from et_exam_end where paper_id=?", Integer.class, id) > 0
                || db.queryForObject("select count(*) from et_user_exam_history where exam_paper_id=?", Integer.class, id) > 0) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, "仅草稿允许修改，已发布或已结束考试请复制为新草稿");
        }
        return current;
    }

    private void requirePaper(boolean valid, String message) {
        if (!valid) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, message);
    }

    @Override @Transactional
    public ExamPaper updateDraftProperties(int id, com.extr.controller.domain.ExamPaperUpdate patch) {
        ExamPaper current = editableDraft(id);
        requirePaper(patch.name() == null || !patch.name().isBlank() && patch.name().length() <= 40, "试卷名称须为1至40个字符");
        requirePaper(patch.duration() == null || patch.duration() > 0 && patch.duration() <= 240, "答题时长须为1至240分钟");
        requirePaper(patch.paper_type() == null || List.of("1", "2", "3").contains(patch.paper_type()), "试卷类别无效");
        requirePaper(patch.summary() == null || patch.summary().length() <= 255, "说明不能超过255个字符");
        float total = patch.total_point() == null ? current.getTotal_point() : patch.total_point();
        int pass = patch.pass_point() == null ? current.getPass_point() : patch.pass_point();
        if (patch.aiGrading() != null) scores.setAiGrading(id, patch.aiGrading());
        if (patch.scaledScore() != null) scores.setMode(current, patch.scaledScore());
        var policy = scores.policy(id);
        boolean scaled = policy != null && policy.enabled();
        requirePaper(Float.isFinite(total) && total > 0 && pass >= 0 && (scaled || pass <= total),
                "总分须为正数，原始计分时及格分须在0至总分之间");
        if (scaled && current.getContent() != null && !current.getContent().isBlank()) {
            requirePaper(Float.compare(total, current.getTotal_point()) == 0, "百分制的卷面满分随题目变化，请在试卷内容中调整");
        }
        requirePaper(examPaperMapper.updateDraftProperties(id, patch) == 1, "试卷属性保存失败");
        ExamPaper result = examPaperMapper.getExamPaperById(id);
        scores.decorate(result);
        return result;
    }

	@Override
	public List<QuestionQueryResult> getQuestionDescribeListByIdList(
			List<Integer> idList) {
		List<QuestionQueryResult> questionList = questionMapper
				.getQuestionAnalysisListByIdList(idList);
		return questionList;
	}

	@Override
	public List<Question> getQuestionListByIdListNew(List<Integer> idList) {
		List<Question> questionList = questionMapper
				.getQuestionListByIdListNew(idList);
		return questionList;
	}

	@Override
	@Transactional
	public void createExamPaper(
			HashMap<Integer, HashMap<Integer, List<QuestionStruts>>> questionMap,
			HashMap<Integer, Integer> questionTypeNum,
			HashMap<Integer, Float> questionTypePoint,
			HashMap<Integer, Float> knowledgePointRate, ExamPaper examPaper) {
		// TODO Auto-generated method stub

		Paper paper = new Paper(questionMap, questionTypeNum, questionTypePoint,knowledgePointRate);
		try {
			paper.createPaper();
		} catch (Exception e1) {
			// TODO Auto-generated catch block
			throw new RuntimeException(e1.getMessage());
		}

		try {
			HashMap<Integer, QuestionStruts> paperQuestionMap = paper
					.getPaperQuestionMap();

			Iterator<Integer> it = paperQuestionMap.keySet().iterator();
			List<Integer> idList = new ArrayList<Integer>();
			while (it.hasNext()) {
				idList.add(it.next());
			}
			List<QuestionQueryResult> questionList = questionMapper
					.getQuestionAnalysisListByIdList(idList);
			for(QuestionQueryResult qqr : questionList){
				qqr.setQuestionPoint(questionTypePoint.get(qqr.getQuestionTypeId()));
			}
			examPaper.setContent(Object2Xml.toXml(questionList));
			examPaperMapper.insertExamPaper(examPaper);
            captureScorePolicy(examPaper);
		} catch (Exception e) {
			e.printStackTrace();
			throw new RuntimeException(e.getMessage());
		}

	}

	@Override
	public List<ExamPaper> getExamPaperListByPaperType(String paperType,
			Page<ExamPaper> page) {
		// TODO Auto-generated method stub
		return examPaperMapper.getExamPaperListByPaperType(paperType, page);
	}

	@Override
	@Transactional
	public void updateExamPaper(ExamPaper examPaper) {
        ExamPaper current = editableDraft(examPaper.getId());
        var policy = scores.policy(current.getId());
        requirePaper(examPaper.getContent() != null && Float.isFinite(examPaper.getTotal_point())
                && examPaper.getTotal_point() > 0 && (policy != null && policy.enabled() || current.getPass_point() <= examPaper.getTotal_point()),
                "题目总分须为正数且不能低于及格分，请先调整草稿及格分");
        requirePaper(examPaperMapper.updateExamPaper(examPaper) == 1, "试卷内容保存失败");
	}

	@Override
	public ExamPaper getExamPaperById(int examPaperId) {
		// TODO Auto-generated method stub
		return examPaperMapper.getExamPaperById(examPaperId);
	}

	@Override
    @Transactional
	public void insertExamPaper(ExamPaper examPaper) {
		// TODO Auto-generated method stub
		examPaperMapper.insertExamPaper(examPaper);
        captureScorePolicy(examPaper);
	}

    private void captureScorePolicy(ExamPaper paper) {
        requirePaper(Float.isFinite(paper.getTotal_point()), "卷面满分无效");
        if (paper.isAiGrading()) scores.setAiGrading(paper.getId(), true);
        scores.create(paper.getId(), ExamScoreService.decimal(paper.getTotal_point()), paper.getPass_point(), paper.isScaledScore());
    }

	@Override
	public List<ExamPaper> getExamPaperList4Exam(int paperType) {
		// TODO Auto-generated method stub
		var papers = examPaperMapper.getExamPaperList4Exam(paperType);
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if(auth!=null && auth.getPrincipal() instanceof com.extr.security.UserInfo user) {
            var excluded=audience.restrictedToOthers(user.getUserid());
            return papers.stream().filter(paper -> !excluded.contains(paper.getId())).toList();
        }
        return papers;
	}

	@Override
	public void addUserExamHistory(ExamHistory examHistory) {
		if (examHistory.getCreateTime() == null) {
			examHistory.setCreateTime(new Date());
		}
		examMapper.addUserExamHistory(examHistory);
	}

	@Override
	public ExamHistory getUserExamHistoryByUserIdAndExamPaperId(int userId,
			int examPaperId) {
		// TODO Auto-generated method stub
		return examMapper.getUserExamHistoryByUserIdAndExamPaperId(userId, examPaperId);
	}

	@Override
	public void updateExamHistory(ExamHistory examHistory) {
		// TODO Auto-generated method stub
		examMapper.updateExamHistory(examHistory);
	}

	@Override
	public ExamHistory getUserExamHistoryByHistId(int histId) {
		// TODO Auto-generated method stub
		return examMapper.getUserExamHistoryByHistId(histId);
	}

	@Override
	public List<ExamHistory> getUserExamHistoryListByUserId(int userId,Page<ExamHistory> page) {
		// TODO Auto-generated method stub
		return examMapper.getUserExamHistoryListByUserId(userId,page);
	}

	@Override
	public void deleteExamPaper(int id) {
		// TODO Auto-generated method stub
		examPaperMapper.deleteExamPaper(id);
	}

}
