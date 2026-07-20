package com.ywdx.qa.service.aliyun;

import com.ywdx.qa.dto.Results;
import com.ywdx.qa.utils.ResultUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Service
public class aliyunService {
    // 云效中心版 OpenAPI 默认接入点和搜索项目接口路径。
    private static final String DEFAULT_DOMAIN = "openapi-rdc.aliyuncs.com";
    private static final String SEARCH_PROJECTS_PATH = "/oapi/v1/projex/organizations/{organizationId}/projects:search";
    private static final String SEARCH_WORKITEMS_PATH = "/oapi/v1/projex/organizations/{organizationId}/workitems:search";
    private static final String LIST_WORKITEM_ACTIVITIES_PATH = "/oapi/v1/projex/organizations/{organizationId}/workitems/{id}/activities";
    private static final String YUNXIAO_TOKEN_HEADER = "x-yunxiao-token";
    private static final String CATEGORY = "Bug";
    private static final String DEFAULT_SPACE_TYPE = "Project";
    private static final String DEFAULT_ORDER_BY = "gmtCreate";
    private static final String DEFAULT_SORT = "desc";
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_PER_PAGE = 20;
    private static final int ACTIVITY_THREAD_COUNT = 16;
    private static final ConcurrentHashMap<String, List<Object>> WORKITEM_ACTIVITY_CACHE = new ConcurrentHashMap<>();

    @Autowired
    private RestTemplate restTemplate;

    /**
     * 搜索云效项目。
     * 入参中 organizationId 和 token/yunxiaoToken 必填；keyword/name 可用于按项目名称模糊查询。
     */
    public Map<String, Object> searchProject(Map<String, Object> params) {
        Results results = new Results();
        String domain = getString(params, "domain");
        String organizationId = getString(params, "organizationId");
        String token = getToken(params);
        Map<String, Object> requestBody = buildSearchProjectsBody(params);

        if (isBlank(domain)) {
            domain = DEFAULT_DOMAIN;
        }
        if (isBlank(organizationId)) {
            results.setFlag("1");
            results.setData("organizationId不能为空");
            return ResultUtils.jsonResult(results);
        }
        if (isBlank(token)) {
            results.setFlag("1");
            results.setData("云效个人访问令牌不能为空");
            return ResultUtils.jsonResult(results);
        }

        try {
            // 拼接中心版项目搜索接口地址：/organizations/{organizationId}/projects:search。
            String url = UriComponentsBuilder.newInstance()
                    .scheme("https")
                    .host(domain)
                    .path(SEARCH_PROJECTS_PATH)
                    .buildAndExpand(organizationId)
                    .toUriString();

            // 云效 OpenAPI 使用 x-yunxiao-token 作为个人访问令牌请求头。
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set(YUNXIAO_TOKEN_HEADER, token);

            HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(requestBody, headers);
            // SearchProjects 成功响应是数组，因此这里用 Object 接收，兼容数组和异常对象。
            ResponseEntity<Object> response = restTemplate.exchange(url, HttpMethod.POST, requestEntity, Object.class);

            results.setFlag("0");
            results.setData(response.getBody());
            return ResultUtils.jsonResult(results);
        } catch (Exception e) {
            e.printStackTrace();
            results.setFlag("1");
            results.setData("搜索云效项目失败: " + e.getMessage());
            return ResultUtils.jsonResult(results);
        }
    }

    /**
     * 搜索云效缺陷工作项。
     * 入参中 organizationId、token/yunxiaoToken、spaceId 必填；keyword/subject 可用于按标题模糊查询。
     */
    public Map<String, Object> searchBugWorkitems(Map<String, Object> params) {
        Results results = new Results();
        String domain = getString(params, "domain");
        String organizationId = getString(params, "organizationId");
        String token = getToken(params);
        String spaceId = getString(params, "spaceId");
        Map<String, Object> requestBody = buildSearchBugWorkitemsBody(params);

        if (isBlank(domain)) {
            domain = DEFAULT_DOMAIN;
        }
        if (isBlank(organizationId)) {
            results.setFlag("1");
            results.setData("organizationId不能为空");
            return ResultUtils.jsonResult(results);
        }
        if (isBlank(token)) {
            results.setFlag("1");
            results.setData("云效个人访问令牌不能为空");
            return ResultUtils.jsonResult(results);
        }
        if (isBlank(spaceId)) {
            results.setFlag("1");
            results.setData("spaceId不能为空");
            return ResultUtils.jsonResult(results);
        }

        try {
            // 拼接中心版工作项搜索接口地址：/organizations/{organizationId}/workitems:search。
            String url = UriComponentsBuilder.newInstance()
                    .scheme("https")
                    .host(domain)
                    .path(SEARCH_WORKITEMS_PATH)
                    .buildAndExpand(organizationId)
                    .toUriString();

            // 云效 OpenAPI 使用 x-yunxiao-token 作为个人访问令牌请求头。
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set(YUNXIAO_TOKEN_HEADER, token);

            Map<String, Object> responseData = searchWorkitemsWithPaging(url, headers, requestBody, params);
            appendActivitiesToWorkitems(responseData, domain, organizationId, headers);

            results.setFlag("0");
            results.setData(responseData);
            return ResultUtils.jsonResult(results);
        } catch (Exception e) {
            e.printStackTrace();
            results.setFlag("1");
            results.setData("搜索云效缺陷工作项失败: " + e.getMessage());
            return ResultUtils.jsonResult(results);
        }
    }


    /**
     * 云效 SearchWorkitems 单页最多可能只返回 perPage 条；fetchAll=true 时自动翻页聚合全量数据。
     */
    private Map<String, Object> searchWorkitemsWithPaging(String url, HttpHeaders headers, Map<String, Object> requestBody, Map<String, Object> params) {
        boolean fetchAll = Boolean.parseBoolean(String.valueOf(getValue(params, "fetchAll", false)));
        int page = parseInt(getValue(params, "page", DEFAULT_PAGE), DEFAULT_PAGE);
        int perPage = parseInt(getValue(params, "perPage", DEFAULT_PER_PAGE), DEFAULT_PER_PAGE);
        List<Object> allList = new ArrayList<>();

        if (!fetchAll) {
            ResponseEntity<Object> response = requestWorkitemsPage(url, headers, requestBody, page, perPage);
            List<Object> list = parseListBody(response.getBody());
            return buildPagedResult(list, list.size(), page, perPage);
        }

        int currentPage = page;
        int maxPage = 100;
        while (currentPage < page + maxPage) {
            ResponseEntity<Object> response = requestWorkitemsPage(url, headers, requestBody, currentPage, perPage);
            List<Object> list = parseListBody(response.getBody());
            allList.addAll(list);
            if (list.size() < perPage) {
                break;
            }
            currentPage++;
        }
        return buildPagedResult(allList, allList.size(), page, perPage);
    }

    private ResponseEntity<Object> requestWorkitemsPage(String url, HttpHeaders headers, Map<String, Object> requestBody, int page, int perPage) {
        Map<String, Object> pageBody = new HashMap<>(requestBody);
        pageBody.put("page", page);
        pageBody.put("perPage", perPage);
        HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(pageBody, headers);
        return restTemplate.exchange(url, HttpMethod.POST, requestEntity, Object.class);
    }

    private List<Object> parseListBody(Object body) {
        if (body instanceof List) {
            return (List<Object>) body;
        }
        if (body instanceof Map) {
            Object list = ((Map<?, ?>) body).get("list");
            if (list instanceof List) {
                return (List<Object>) list;
            }
            Object data = ((Map<?, ?>) body).get("data");
            if (data instanceof List) {
                return (List<Object>) data;
            }
        }
        return new ArrayList<>();
    }

    private Map<String, Object> buildPagedResult(List<Object> list, int totalCount, int page, int perPage) {
        Map<String, Object> data = new HashMap<>();
        data.put("list", list);
        data.put("totalCount", totalCount);
        data.put("page", page);
        data.put("perPage", perPage);
        return data;
    }

    /**
     * 为每个工作项补充动态记录，前端可用 workitem.transitioned 的 eventTime 做真实状态流转统计。
     */
    private void appendActivitiesToWorkitems(Map<String, Object> responseData, String domain, String organizationId, HttpHeaders headers) {
        Object listObject = responseData.get("list");
        if (!(listObject instanceof List)) {
            return;
        }
        List<Object> list = (List<Object>) listObject;
        int threadCount = Math.min(ACTIVITY_THREAD_COUNT, Math.max(1, list.size()));
        ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
        try {
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (Object item : list) {
                futures.add(CompletableFuture.runAsync(() -> appendActivitiesToWorkitem(item, domain, organizationId, headers), executorService));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        } finally {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private void appendActivitiesToWorkitem(Object item, String domain, String organizationId, HttpHeaders headers) {
        if (!(item instanceof Map)) {
            return;
        }
        Map<String, Object> workitem = (Map<String, Object>) item;
        String workitemId = getWorkitemId(workitem);
        if (isBlank(workitemId)) {
            workitem.put("activities", new ArrayList<>());
            return;
        }
        String cacheKey = buildActivityCacheKey(organizationId, workitem);
        List<Object> activities = WORKITEM_ACTIVITY_CACHE.get(cacheKey);
        if (activities == null) {
            activities = listWorkitemActivities(domain, organizationId, headers, workitemId);
            WORKITEM_ACTIVITY_CACHE.put(cacheKey, activities);
        }
        workitem.put("activities", new ArrayList<>(activities));
    }

    private List<Object> listWorkitemActivities(String domain, String organizationId, HttpHeaders headers, String workitemId) {
        String url = UriComponentsBuilder.newInstance()
                .scheme("https")
                .host(domain)
                .path(LIST_WORKITEM_ACTIVITIES_PATH)
                .buildAndExpand(organizationId, workitemId)
                .toUriString();
        HttpEntity<Object> requestEntity = new HttpEntity<>(headers);
        ResponseEntity<Object> response = restTemplate.exchange(url, HttpMethod.GET, requestEntity, Object.class);
        return parseListBody(response.getBody());
    }

    private String buildActivityCacheKey(String organizationId, Map<String, Object> workitem) {
        return organizationId + ":" + getWorkitemId(workitem) + ":" + getWorkitemModifiedVersion(workitem);
    }

    private String getWorkitemModifiedVersion(Map<String, Object> workitem) {
        Object modified = workitem.get("gmtModified");
        if (modified == null) {
            modified = workitem.get("updateStatusAt");
        }
        return String.valueOf(modified) + ":" + getWorkitemStatusId(workitem);
    }

    private String getWorkitemStatusId(Map<String, Object> workitem) {
        Object status = workitem.get("status");
        if (status instanceof Map) {
            Object id = ((Map<?, ?>) status).get("id");
            if (id == null) {
                id = ((Map<?, ?>) status).get("identifier");
            }
            return id == null ? "" : String.valueOf(id);
        }
        return "";
    }

    private String getWorkitemId(Map<String, Object> workitem) {
        Object id = workitem.get("id");
        if (id == null) {
            id = workitem.get("identifier");
        }
        return id == null ? null : String.valueOf(id);
    }

    private int parseInt(Object value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * 组装云效 SearchProjects 请求体；未传分页和排序参数时使用默认值。
     */
    private Map<String, Object> buildSearchProjectsBody(Map<String, Object> params) {
        Map<String, Object> body = new HashMap<>();
        if (params == null) {
            body.put("conditions", "");
            body.put("extraConditions", "");
            body.put("orderBy", DEFAULT_ORDER_BY);
            body.put("page", DEFAULT_PAGE);
            body.put("perPage", DEFAULT_PER_PAGE);
            body.put("sort", DEFAULT_SORT);
            return body;
        }

        body.put("conditions", buildConditions(params));
        body.put("extraConditions", getValue(params, "extraConditions", ""));
        body.put("orderBy", getValue(params, "orderBy", DEFAULT_ORDER_BY));
        body.put("page", getValue(params, "page", DEFAULT_PAGE));
        body.put("perPage", getValue(params, "perPage", DEFAULT_PER_PAGE));
        body.put("sort", getValue(params, "sort", DEFAULT_SORT));
        return body;
    }


    /**
     * 组装云效 SearchWorkitems 请求体，固定 category=Bug 表示只搜索缺陷类型。
     */
    private Map<String, Object> buildSearchBugWorkitemsBody(Map<String, Object> params) {
        Map<String, Object> body = new HashMap<>();
        body.put("category", CATEGORY);
        body.put("conditions", buildBugConditions(params));
        body.put("orderBy", getValue(params, "orderBy", DEFAULT_ORDER_BY));
        body.put("page", getValue(params, "page", DEFAULT_PAGE));
        body.put("perPage", getValue(params, "perPage", DEFAULT_PER_PAGE));
        body.put("sort", getValue(params, "sort", DEFAULT_SORT));
        body.put("spaceId", getValue(params, "spaceId", ""));
        body.put("spaceType", getValue(params, "spaceType", DEFAULT_SPACE_TYPE));
        return body;
    }

    /**
     * 优先使用调用方传入的原始 conditions；否则根据 keyword/subject 生成缺陷标题模糊查询条件。
     */
    private String buildBugConditions(Map<String, Object> params) {
        String conditions = getString(params, "conditions");
        if (!isBlank(conditions)) {
            return conditions;
        }

        String keyword = getString(params, "keyword");
        if (isBlank(keyword)) {
            keyword = getString(params, "subject");
        }
        if (isBlank(keyword)) {
            return "";
        }

        return "{\"conditionGroups\":[[{\"fieldIdentifier\":\"subject\",\"operator\":\"CONTAINS\","
                + "\"value\":[\"" + escapeJson(keyword) + "\"],\"toValue\":null,"
                + "\"className\":\"string\",\"format\":\"input\"}]]}";
    }

    /**
     * 优先使用调用方传入的原始 conditions；否则根据 keyword/name 生成项目名称模糊查询条件。
     */
    private String buildConditions(Map<String, Object> params) {
        String conditions = getString(params, "conditions");
        if (!isBlank(conditions)) {
            return conditions;
        }

        String keyword = getString(params, "keyword");
        if (isBlank(keyword)) {
            keyword = getString(params, "name");
        }
        if (isBlank(keyword)) {
            return "";
        }

        return "{\"conditionGroups\":[[{\"className\":\"string\",\"fieldIdentifier\":\"name\","
                + "\"format\":\"input\",\"operator\":\"CONTAINS\",\"toValue\":null,\"value\":[\""
                + escapeJson(keyword) + "\"]}]]}";
    }

    // 兼容 token 和 yunxiaoToken 两种入参名称。
    private String getToken(Map<String, Object> params) {
        String token = getString(params, "token");
        if (isBlank(token)) {
            token = getString(params, "yunxiaoToken");
        }
        return token;
    }

    private Object getValue(Map<String, Object> params, String key, Object defaultValue) {
        Object value = params.get(key);
        return value == null ? defaultValue : value;
    }

    private String getString(Map<String, Object> params, String key) {
        if (params == null) {
            return null;
        }
        Object value = params.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
