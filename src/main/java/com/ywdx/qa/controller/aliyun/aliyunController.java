package com.ywdx.qa.controller.aliyun;

import com.ywdx.qa.service.aliyun.aliyunService;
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

}
