package com.ywdx.qa.utils;

import com.ywdx.qa.dto.Results;
import org.springframework.web.multipart.MultipartFile;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.HashMap;

public class UploadFileUtil {


    // 项目doc文件夹路径 - 修正为src目录下
    private static final String DOC_PATH = System.getProperty("user.dir") + "/src/doc/";

    /**
     * 上传Excel文件到项目src/doc文件夹，文件名为input
     * @param file 上传的Excel文件
     * @return 文件保存的完整路径
     */
    public static Map<String, Object> uploadExcelToDoc(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传文件不能为空");
        }

        // 验证是否为Excel文件
        if (!isValidExcelFile(file.getOriginalFilename())) {
            throw new IllegalArgumentException("只支持Excel文件上传(.xlsx, .xls)");
        }

        // 创建doc目录
        File docDirectory = new File(DOC_PATH);
        if (!docDirectory.exists()) {
            docDirectory.mkdirs();
        }

        try {
            // 固定文件名为input，并保留原始扩展名
            String originalFilename = file.getOriginalFilename();
            String extension = getFileExtension(originalFilename);
            String newFileName = "input" + extension; // 命名为input并保留原始扩展名

            String inputPath = DOC_PATH + newFileName;
            File destFile = new File(inputPath);



            // 如果文件已存在，则覆盖
            if (destFile.exists()) {
                destFile.delete(); // 删除原有文件
            }

            // 保存文件
            file.transferTo(destFile);

            // 生成 output 文件（与 input 文件同类型）
            String outputFileName = "output" + extension;
            String outputPath = DOC_PATH + outputFileName;

            Map<String, String> fileMap = new HashMap<>();
            fileMap.put("inputPath", inputPath);
            fileMap.put("outputPath", outputPath);

            Results results = new Results();
            results.setFlag("0");
            results.setData(fileMap);
            return ResultUtils.jsonResult(results);

        } catch (IOException e) {
            throw new RuntimeException("Excel文件上传失败", e);
        }
    }

    /**
     * 验证是否为有效的Excel文件
     * @param fileName 文件名
     * @return 是否为Excel文件
     */
    private static boolean isValidExcelFile(String fileName) {
        if (fileName == null) {
            return false;
        }

        String extension = getFileExtension(fileName).toLowerCase();
        return extension.equals(".xlsx") || extension.equals(".xls");
    }

    /**
     * 获取文件扩展名
     * @param fileName 原始文件名
     * @return 文件扩展名（包含.号）
     */
    private static String getFileExtension(String fileName) {
        if (fileName == null || !fileName.contains(".")) {
            return "";
        }
        return fileName.substring(fileName.lastIndexOf("."));
    }
}
