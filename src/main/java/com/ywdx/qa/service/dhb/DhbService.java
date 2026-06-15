package com.ywdx.qa.service.dhb;

import com.ywdx.qa.dto.Results;
import com.ywdx.qa.utils.ResultUtils;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

@Service
public class DhbService {
    private static final String DEV = "https://dev.yangwudongxi.com/";
    private static final String TEST = "https://test.yangwudongxi.com/";
    private static final String SUN = "https://sun.yangwudongxi.com/";
    private static final String OXI = "https://oxi.yangwudongxi.com/";

    public Map<String, Object> creatProject(Map<String, String> params, HttpServletRequest request) {
        Results results = new Results();
        results.setFlag("0");
        results.setResult("hello world!");
        results.setData("hello world!");
        return ResultUtils.jsonResult(results);
    }
}
