package com.ywdx.qa.controller.dhb;

import com.ywdx.qa.service.dhb.DhbService;
import com.ywdx.qa.utils.DownloadFileUtil;
import com.ywdx.qa.utils.ReadExcelUtil;
import com.ywdx.qa.utils.UploadFileUtil;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.Map;

@Api("DHB")
@RestController
@RequestMapping(value = "/qaPlatform/dhb")
public class dhbController {

    @Autowired
    DhbService dhbService;
    @Autowired
    ReadExcelUtil readExcelUtil;

    @ApiOperation("一键项目创建")
    @PostMapping("/creatProject")
    public Map<String, Object> creatProject(@RequestBody Map<String, String> params, HttpServletRequest request)
            throws UnsupportedEncodingException {
        return dhbService.creatProject(params, request);
    }



    @ApiOperation("微信提取ai批量识别")
    @PostMapping("/aiReadExcel")
    public Map<String, Object> aiReadExcel(@RequestBody Map<String, String> params) throws UnsupportedEncodingException {
        String inputFilePath = params.get("inputFilePath");
        String outputFilePath = params.get("outputFilePath");
        return readExcelUtil.processExcel(inputFilePath, outputFilePath);
    }

    @ApiOperation("文件上传")
    @PostMapping("/uploadExcel")
    public Map<String, Object> uploadExcel(@RequestParam("file") MultipartFile file) {
        return UploadFileUtil.uploadExcelToDoc(file);
    }

    @ApiOperation("文件下载")
    @GetMapping("/downloadExcel")
    public void downloadOutput(HttpServletResponse response) {
        try {
            if (!DownloadFileUtil.isOutputFileExist()) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                response.getWriter().write("输出文件不存在，请先完成处理流程");
                return;
            }
            DownloadFileUtil.downloadOutputFile(response);
        } catch (IOException e) {
            e.printStackTrace();
            try {
                response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                response.getWriter().write("下载失败: " + e.getMessage());
            } catch (IOException ioException) {
                ioException.printStackTrace();
            }
        }
    }
}
