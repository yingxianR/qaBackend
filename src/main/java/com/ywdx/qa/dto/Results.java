package com.ywdx.qa.dto;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Results {
    private String flag;
    private Boolean success;
    private String result;
    private Object data = new HashMap<>();
    //    private String order;
//    private ArrayList list;
//    private ArrayList failList;
//    private ArrayList successList;
//    private Object apiCount;
//    private Object Oresult;
//    private Object requestStr;
//    private String api;
//    private String reportId;
//    private String gmtCreator;
//    private String successResult;
//    private String allResult;
//    private String env;
//    private Map<String,String> successMap;

    // 添加getFlag方法
    public String getFlag() {
        return flag;
    }

    // 添加setFlag方法
    public void setFlag(String flag) {
        this.flag = flag;
    }

     // success字段的getter和setter
    public Boolean getSuccess() {
        return success;
    }

    public void setSuccess(Boolean success) {
        this.success = success;
    }

    // result字段的getter和setter
    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    // getter 和 setter 方法
    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data != null ? data : new Object();
    }



}
