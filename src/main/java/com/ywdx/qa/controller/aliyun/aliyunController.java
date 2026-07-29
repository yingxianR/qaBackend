package com.ywdx.qa.controller.aliyun;

import com.ywdx.qa.service.aliyun.aliyunService;
import com.ywdx.qa.service.aliyun.HealthAnalysisService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Api("AliYun")
@RestController
@RequestMapping(value = "/qaPlatform/aliyun")
public class aliyunController {

    @Autowired
    aliyunService aliyunService;

    @Autowired
    HealthAnalysisService healthAnalysisService;

    @ApiOperation("搜索云效项目")
    @PostMapping("/searchProjectByAliyun")
    public Map<String, Object> searchProject(@RequestBody Map<String, Object> params) {
        // 备用云效入口，复用同一个搜索项目服务实现。
        return aliyunService.searchProject(params);
    }
    @ApiOperation("搜索云效缺陷工作项")
    @PostMapping("/searchBugWorkitemsByAliyun")
    public Map<String, Object> searchBugWorkitems(@RequestBody Map<String, Object> params) {
        // 搜索类型固定为缺陷，具体云效 SearchWorkitems 调用由 aliyunService 处理。
        return aliyunService.searchBugWorkitems(params);
    }

    @ApiOperation("搜索云效需求工作项")
    @PostMapping("/searchRequirementWorkitemsByAliyun")
    public Map<String, Object> searchRequirementWorkitems(@RequestBody Map<String, Object> params) {
        // 搜索类型固定为需求，并补充实际工时明细，供研发测试健康度工具选择需求。
        return healthAnalysisService.searchRequirementWorkitems(params);
    }

    @ApiOperation("研发测试健康度分析")
    @PostMapping("/analyzeDevTestHealthByAliyun")
    public Map<String, Object> analyzeDevTestHealth(@RequestBody Map<String, Object> params) {
        return healthAnalysisService.analyzeDevTestHealth(params);
    }

}
