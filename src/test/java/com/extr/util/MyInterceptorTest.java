package com.extr.util;

import java.sql.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.apache.ibatis.binding.MapperMethod.ParamMap;
import org.apache.ibatis.builder.StaticSqlSource;
import org.apache.ibatis.executor.statement.*;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MyInterceptorTest {
    static class Scheduled extends MyInterceptor {
        final CountDownLatch blocked=new CountDownLatch(1),release=new CountDownLatch(1);
        @Override public void setTotalRecord(BoundSql sql,MappedStatement mapped,Connection c,Page<?> page) throws SQLException {
            if(Thread.currentThread().getName().equals("page-A")) {
                blocked.countDown();try{if(!release.await(5,TimeUnit.SECONDS))throw new SQLException("timeout");}catch(InterruptedException e){throw new SQLException(e);}
            }
            super.setTotalRecord(sql,mapped,c,page);
        }
    }
    RoutingStatementHandler handler(Page<?> page) {
        var config=new Configuration();var params=new ParamMap<Object>();params.put("page",page);
        var mapped=new MappedStatement.Builder(config,"audit.select",new StaticSqlSource(config,"select id from audit where owner_id=7"),SqlCommandType.SELECT).build();
        return new RoutingStatementHandler(null,mapped,params,RowBounds.DEFAULT,null,mapped.getBoundSql(params));
    }
    Invocation invocation(RoutingStatementHandler handler,Connection c,AtomicBoolean proceeded) throws Exception {
        return new Invocation(handler,StatementHandler.class.getMethod("prepare",Connection.class,Integer.class),new Object[]{c,0}) {
            @Override public Object proceed(){proceeded.set(true);return null;}
        };
    }
    Connection connection() throws SQLException {
        Connection c=mock(Connection.class);
        when(c.prepareStatement(anyString())).thenAnswer(call->{
            var statement=mock(PreparedStatement.class);var rows=mock(ResultSet.class);
            when(rows.next()).thenReturn(true,false);
            when(rows.getInt(1)).thenReturn(Thread.currentThread().getName().equals("page-A")?20:200);
            when(statement.executeQuery()).thenReturn(rows);return statement;
        });return c;
    }
    @Test void concurrentPagedNullAndAllRequestsNeverShareBoundsOrCounts() throws Throwable {
        for(String mode:new String[]{"paged","null","all"}) {
            var interceptor=new Scheduled();var a=new Page<Object>();a.setPageSize(5);
            var b=new Page<Object>();b.setPageNo(2);b.setPageSize(20);b.setGetAllRecord(mode.equals("all"));
            var ha=handler(a);var hb=handler(mode.equals("null")?null:b);
            var error=new AtomicReference<Throwable>();var ca=connection();var cb=connection();
            var ia=invocation(ha,ca,new AtomicBoolean());var ib=invocation(hb,cb,new AtomicBoolean());
            Thread first=new Thread(()->{try{interceptor.intercept(ia);}catch(Throwable e){error.set(e);}},"page-A");
            first.start();assertTrue(interceptor.blocked.await(5,TimeUnit.SECONDS));
            try{interceptor.intercept(ib);}finally{interceptor.release.countDown();}
            first.join(5000);assertFalse(first.isAlive());if(error.get()!=null)throw error.get();
            assertTrue(ha.getBoundSql().getSql().endsWith("limit 0,5"),mode);assertEquals(20,a.getTotalRecord());
            if(mode.equals("paged")){assertTrue(hb.getBoundSql().getSql().endsWith("limit 20,20"));assertEquals(200,b.getTotalRecord());}
            else assertFalse(hb.getBoundSql().getSql().contains("limit"));
        }
    }
    @Test void countFailureDoesNotProceedWithAnUnboundedSelect() throws Exception {
        var c=mock(Connection.class);when(c.prepareStatement(anyString())).thenThrow(new SQLException("count failed"));
        var proceeded=new AtomicBoolean();var invocation=invocation(handler(new Page<>()),c,proceeded);
        assertThrows(SQLException.class,()->new MyInterceptor().intercept(invocation));assertFalse(proceeded.get());
    }
    @Test void mapperParametersWithoutPageProceedWithoutLookingUpAMissingKey() throws Throwable {
        var handler=handler(null);
        var parameters=(ParamMap<?>)handler.getBoundSql().getParameterObject();parameters.remove("page");
        var proceeded=new AtomicBoolean();
        new MyInterceptor().intercept(invocation(handler,connection(),proceeded));
        assertTrue(proceeded.get());assertFalse(handler.getBoundSql().getSql().contains("limit"));
    }
}
