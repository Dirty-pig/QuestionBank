package com.extr.util;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;
import org.apache.ibatis.executor.statement.RoutingStatementHandler;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.*;

@Intercepts(@Signature(method = "prepare", type = StatementHandler.class, args = {Connection.class, Integer.class}))
public class MyInterceptor implements Interceptor {
    @Override public Object intercept(Invocation invocation) throws Throwable {
        var handler = (RoutingStatementHandler) invocation.getTarget();
        var delegate = (StatementHandler) ReflectUtil.getFieldValue(handler, "delegate");
        BoundSql sql = delegate.getBoundSql();
        if (!(sql.getParameterObject() instanceof Map<?, ?> params) || !params.containsKey("page") || params.get("page") == null) return invocation.proceed();
        if (!(params.get("page") instanceof Page<?> page)) throw new IllegalArgumentException("分页参数无效");
        if (page.isGetAllRecord()) return invocation.proceed();
        if (page.getPageNo() < 1 || page.getPageSize() < 1) throw new IllegalArgumentException("分页参数无效");
        var statement = (MappedStatement) ReflectUtil.getFieldValue(delegate, "mappedStatement");
        setTotalRecord(sql, statement, (Connection) invocation.getArgs()[0], page);
        ReflectUtil.setFieldValue(sql, "sql", getMySqlPageSql(page, new StringBuffer(sql.getSql())));
        // A failed count must propagate; never execute an accidentally unbounded query.
        return invocation.proceed();
    }

    @Override public Object plugin(Object target) { return Plugin.wrap(target, this); }
    @Override public void setProperties(Properties properties) { }
    public String getPageSql() { return null; }
    public String getMySqlPageSql(Page<?> page, StringBuffer sql) {
        if (!page.isGetAllRecord()) sql.append(" limit ").append(((long) page.getPageNo() - 1) * page.getPageSize()).append(",").append(page.getPageSize());
        return sql.toString();
    }
    public String getCountSql(String sql) { return "select count(1) from (" + sql + ") sb"; }
    public void setTotalRecord(BoundSql sql, MappedStatement statement, Connection connection, Page<?> page) throws SQLException {
        String count = getCountSql(sql.getSql());
        var countSql = new BoundSql(statement.getConfiguration(), count, sql.getParameterMappings(), sql.getParameterObject());
        sql.getAdditionalParameters().forEach(countSql::setAdditionalParameter);
        var parameters = statement.getConfiguration().newParameterHandler(statement, sql.getParameterObject(), countSql);
        try (var prepared = connection.prepareStatement(count)) {
            parameters.setParameters(prepared);
            try (var rows = prepared.executeQuery()) {
                if (!rows.next()) throw new SQLException("分页计数未返回结果");
                page.setTotalRecord(rows.getInt(1));
            }
        }
    }
}
