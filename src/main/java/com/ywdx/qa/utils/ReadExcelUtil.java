package com.ywdx.qa.utils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ywdx.qa.dto.Results;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

@Component
public class ReadExcelUtil {

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private LoginUtil loginUtil;

    public Map<String, Object> processExcel(String inputFilePath, String outputFilePath) {
        Results results = new Results();

        try {
            FileInputStream fis = new FileInputStream(inputFilePath);
            Workbook workbook = new XSSFWorkbook(fis);
            FileOutputStream fos = new FileOutputStream(outputFilePath);
            Sheet sheet = workbook.getSheetAt(0);
            ObjectMapper objectMapper = new ObjectMapper();
            boolean skipFirst = true;

            for (Row row : sheet) {
                if (skipFirst) {
                    skipFirst = false;
                    continue;
                }

                Cell inputCell = row.getCell(0);
                if (inputCell == null) {
                    continue;
                }

                String inputValue = getCellValueAsString(inputCell);
                if (isBlank(inputValue)) {
                    continue;
                }

                String apiResult = callApi(inputValue.trim());
                Map<String, Object> responseMap = objectMapper.readValue(apiResult, Map.class);
                Map<String, Object> dataMap = (Map<String, Object>) responseMap.get("data");
                String resultData = (String) dataMap.get("result");

                Cell outputCell = row.getCell(1);
                if (outputCell == null) {
                    outputCell = row.createCell(1);
                }
                outputCell.setCellValue(resultData);

                Map<String, Object> resultDataMap = objectMapper.readValue(resultData, Map.class);
                String formattedResult = formatAiResult(resultDataMap, objectMapper);

                Cell jsonCell = row.getCell(2);
                if (jsonCell == null) {
                    jsonCell = row.createCell(2);
                }
                jsonCell.setCellValue(formattedResult);
            }

            workbook.write(fos);
            fos.close();
            workbook.close();
            fis.close();
        } catch (Exception e) {
            e.printStackTrace();
        }

        results.setFlag("0");
        results.setData("Excel处理完成，结果已保存到: " + outputFilePath);
        return ResultUtils.jsonResult(results);
    }

    private String formatAiResult(Map<String, Object> resultDataMap, ObjectMapper objectMapper) throws Exception {
        Map<String, Object> brandList = (Map<String, Object>) resultDataMap.get("部品品牌");
        Map<String, Object> fullCampaignList = (Map<String, Object>) resultDataMap.get("全案标签");
        Map<String, Object> spaceList = (Map<String, Object>) resultDataMap.get("空间标签");

        StringBuilder formattedMap = new StringBuilder();
        formattedMap.append("部品品牌: ").append(objectMapper.writeValueAsString(brandList)).append(",\n");
        formattedMap.append("全案标签: ").append(objectMapper.writeValueAsString(fullCampaignList)).append(",\n");

        Map<String, Object> spacePartsMap = new HashMap<>();
        if (spaceList != null) {
            for (Map.Entry<String, Object> spaceEntry : spaceList.entrySet()) {
                String spaceKey = spaceEntry.getKey();
                Map<String, Object> spaceValue = (Map<String, Object>) spaceEntry.getValue();
                if (spaceValue != null) {
                    spacePartsMap.put(spaceKey, spaceValue.get("部品标签"));
                }
            }
        }
        formattedMap.append("空间标签: ").append(objectMapper.writeValueAsString(spacePartsMap));
        return formattedMap.toString();
    }

    private String getCellValueAsString(Cell cell) {
        if (cell == null) {
            return null;
        }

        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                }
                return String.valueOf(cell.getNumericCellValue());
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                return cell.getCellFormula();
            default:
                return "";
        }
    }

    private String callApi(String input) {
        String token = loginUtil.loginApi();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Accept", "application/json");
        headers.set("Authorization", token);

        Map<String, String> params = new HashMap<>();
        params.put("query", input);
        params.put("password", "6561933435695365");

        HttpEntity<Map<String, String>> requestEntity = new HttpEntity<>(params, headers);
        return restTemplate.postForObject("https://dev.yangwudongxi.com/esthetics-dhb-api/api/aiprojectmessage/v1/testai", requestEntity, String.class);
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
