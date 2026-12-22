package com.extr.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.extr.controller.domain.PaperAssembly;
import com.extr.controller.domain.QuestionQueryResult;

public interface PaperAssemblyMapper {
    List<PaperAssembly.CategoryRow> categories();
    List<QuestionQueryResult> candidates(@Param("scopes") List<PaperAssembly.Scope> scopes);
    List<PaperAssembly.Stage> stages();
    List<PaperAssembly.Membership> stageMemberships(@Param("ids") List<Integer> ids, @Param("keys") List<Integer> keys);
    List<PaperAssembly.Membership> bankMemberships(@Param("ids") List<Integer> ids,
            @Param("scopes") List<PaperAssembly.Scope> scopes);
}
