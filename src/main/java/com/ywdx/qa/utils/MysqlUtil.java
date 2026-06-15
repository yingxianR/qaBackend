package com.ywdx.qa.utils;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

@Component
public class MysqlUtil {

    private static final String URL = "jdbc:mysql://localhost:3306?useUnicode=true&characterEncoding=UTF-8";
    private static final String USER = "root";
    private static final String PASSWORD = "root";
    private static Connection conn;

    private static Connection getQaConn() throws SQLException {
        if (conn == null || conn.isClosed()) {
            conn = DriverManager.getConnection(URL, USER, PASSWORD);
        }
        return conn;
    }

    public void executeSql(String sql) throws SQLException {
        Statement stmt = getQaConn().createStatement();
        stmt.execute(sql);
    }

    public int executeUpdateSql(String sql) throws SQLException {
        Statement stmt = getQaConn().createStatement();
        return stmt.executeUpdate(sql);
    }

    public ResultSet executeQuerySql(String sql) throws SQLException {
        Statement stmt = getQaConn().createStatement();
        return stmt.executeQuery(sql);
    }
}
