package com.ywdx.qa.utils;

import ch.qos.logback.core.BasicStatusManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


@SpringBootTest
public class ReadExcelUtilTest {
//
//    @Autowired
//    private ReadExcelUtil readExcelUtil;
//
//    @Test
//    public void testProcessExcelFile() {
//        String inputFile = "input.xlsx";  // 根目录下的文件
//        String outputFile = "output.xlsx";
//        readExcelUtil.processExcel(inputFile, outputFile);
//
//        System.out.println("Excel文件处理测试完成");
//    }


    @Autowired
    private MysqlUtil mysqlUtil;
    @Test
    public void testSqlQuery() throws SQLException {
        String sql="select * from mysql.demo where name like '%小%';";
        ResultSet rs = mysqlUtil.executeQuerySql(sql);
        List<Map<String, String>> list = new ArrayList<>(); // 声明list

        while (rs.next()){
            Map<String,String> map = new HashMap<>();
            System.out.println(rs.getString("name"));
            map.put("dataName",rs.getString("name"));
            list.add(map);

        }
        System.out.println("++++++++++++++++++++++++++++++");
        System.out.println(list);
        System.out.println("------------------------------");    }
//
//    @Autowired
//    private MysqlUtil mysqlUtil2;
//    @Test
//    public void testSqlInsert() throws SQLException {
//        String sql="Update mysql.demo SET name = '小白猫' where name = '小红帽';";
//        Integer rs = mysqlUtil2.executeUpdateSql(sql);
//        System.out.println("++++++++++++++++++++++++++++++");
//        System.out.println(rs);
//        System.out.println("------------------------------");
//    }
}