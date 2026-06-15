package com.ywdx.qa.utils;

import com.ywdx.qa.dto.Results;

import javax.servlet.http.HttpServletResponse;
import java.io.*;
import java.net.URLEncoder;
import java.util.Map;

public class DownloadFileUtil {

    // 项目doc文件夹路径
    private static final String DOC_PATH = System.getProperty("user.dir") + "/src/doc/";

    /**
     * 下载output文件
     * @param response HTTP响应对象
     * @param fileName 要下载的文件名，默认为output
     * @throws IOException 文件操作异常
     */
    public static void downloadOutputFile(HttpServletResponse response, String fileName) throws IOException {
        if (fileName == null || fileName.trim().isEmpty()) {
            fileName = "output";
        }

        // 构建文件完整路径
        String filePath = DOC_PATH + fileName;
        File file = new File(filePath);

        // 检查文件是否存在
        if (!file.exists()) {
            throw new FileNotFoundException("文件不存在: " + filePath);
        }

        // 设置响应头
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");

        // 处理中文文件名编码问题
        String encodedFileName = URLEncoder.encode(fileName, "UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + encodedFileName + "\"");
        response.setContentLengthLong(file.length());

        // 读取文件并写入响应流
        try (InputStream inputStream = new FileInputStream(file);
             BufferedInputStream bufferedInputStream = new BufferedInputStream(inputStream);
             OutputStream outputStream = response.getOutputStream()) {

            byte[] buffer = new byte[8192]; // 8KB缓冲区
            int bytesRead;

            while ((bytesRead = bufferedInputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }

            outputStream.flush();

        }
    }

    /**
     * 下载output文件（默认文件名）
     * @param response HTTP响应对象
     * @throws IOException 文件操作异常
     */
    public static Map<String, Object> downloadOutputFile(HttpServletResponse response) throws IOException {
        downloadOutputFile(response, "output.xlsx"); // 默认下载output.xlsx
        Results results = new Results();
        results.setFlag("0");
        results.setData("操作成功");
        return ResultUtils.jsonResult(results);
    }

    /**
     * 检查output文件是否存在
     * @param fileName 要检查的文件名
     * @return 文件是否存在
     */
    public static boolean isOutputFileExist(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            fileName = "output.xlsx"; // 默认检查output.xlsx
        }

        String filePath = DOC_PATH + fileName;
        File file = new File(filePath);
        return file.exists() && file.isFile();
    }

    /**
     * 检查默认output文件是否存在
     * @return 文件是否存在
     */
    public static boolean isOutputFileExist() {
        return isOutputFileExist("output.xlsx");
    }
}
