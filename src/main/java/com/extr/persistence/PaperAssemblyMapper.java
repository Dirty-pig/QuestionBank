package com.extr.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.extr.controller.domain.PaperAssembly;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.controller.domain.SelfAssessment;

public interface PaperAssemblyMapper {
    List<PaperAssembly.CategoryRow> categories();
    List<QuestionQueryResult> candidates(@Param("scopes") List<PaperAssembly.Scope> scopes);
    List<PaperAssembly.Stage> stages();
    List<PaperAssembly.Membership> stageMemberships(@Param("ids") List<Integer> ids, @Param("keys") List<Integer> keys);
    List<PaperAssembly.Membership> bankMemberships(@Param("ids") List<Integer> ids,
            @Param("scopes") List<PaperAssembly.Scope> scopes);
    List<SelfAssessment.BankMembership> selfAssessmentMemberships(@Param("ai") boolean ai, @Param("fieldIds") List<Integer> fieldIds);
    int selfAssessmentPoolSize(@Param("ai") boolean ai, @Param("stageIds") List<Integer> stageIds, @Param("fieldIds") List<Integer> fieldIds);
    List<Integer> selfAssessmentPool(@Param("ai") boolean ai, @Param("stageIds") List<Integer> stageIds, @Param("fieldIds") List<Integer> fieldIds);
    List<QuestionQueryResult> selfAssessmentQuestions(@Param("ai") boolean ai, @Param("stageIds") List<Integer> stageIds,
            @Param("fieldIds") List<Integer> fieldIds,
            @Param("ids") List<Integer> ids);
}
