package com.ywdx.qa.utils;

import com.ywdx.qa.dto.Results;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;

public class ResultUtils {

    private static final String SUCCESS_FLAG = "0";
    private static final String FAILED_FLAG = "1";

    public static Map<String,Object> jsonResult(Results results){
        Map<String, Object> response = new HashMap<>();

        if(FAILED_FLAG.equals(results.getFlag())){
            response.put("status", "FAILED");
            response.put("msg", "false");
            response.put("data", results.getData());
            return response;

        }else if(SUCCESS_FLAG.equals(results.getFlag())){
            response.put("status", "SUCCESS");
            response.put("msg", "success");
            response.put("data", results.getData());
            return response;
        }else{
            return new HashMap<>(); // 返回空Map而不是null
        }
    }
}
