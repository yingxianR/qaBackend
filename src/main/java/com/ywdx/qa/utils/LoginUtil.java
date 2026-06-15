package com.ywdx.qa.utils;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Component
public class LoginUtil {
    @Autowired
    public RestTemplate restTemplate;

    public String loginApi() {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);

            MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
            formData.add("userName", "阿纲1");
            formData.add("password", "123456Ab");

            HttpEntity<MultiValueMap<String, String>> requestEntity = new HttpEntity<>(formData, headers);
            String result = restTemplate.postForObject(
                    "https://test.yangwudongxi.com/esthetics-dhb-api/api/login/v1/login",
                    requestEntity,
                    String.class
            );

            ObjectMapper objectMapper = new ObjectMapper();
            Map<String, Object> responseMap = objectMapper.readValue(result, Map.class);
            Map<String, Object> dataMap = (Map<String, Object>) responseMap.get("data");
            Map<String, Object> resultMap = (Map<String, Object>) dataMap.get("result");
            return (String) resultMap.get("token");
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }
}
