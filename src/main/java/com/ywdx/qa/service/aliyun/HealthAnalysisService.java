package com.ywdx.qa.service.aliyun;

import com.ywdx.qa.dto.Results;
import com.ywdx.qa.utils.ResultUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Service
public class HealthAnalysisService {
    private static final Logger LOGGER = LoggerFactory.getLogger(HealthAnalysisService.class);
    private static final String DEFAULT_DOMAIN = "openapi-rdc.aliyuncs.com";
    private static final String SEARCH_WORKITEMS_PATH = "/oapi/v1/projex/organizations/{organizationId}/workitems:search";
    private static final String GET_WORKITEM_PATH = "/oapi/v1/projex/organizations/{organizationId}/workitems/{id}";
    private static final String LIST_EFFORT_RECORDS_PATH = "/oapi/v1/projex/organizations/{organizationId}/workitems/{id}/effortRecords";
    private static final String LIST_RELATION_RECORDS_PATH = "/oapi/v1/projex/organizations/{organizationId}/workitems/{id}/relationRecords";
    private static final String YUNXIAO_TOKEN_HEADER = "x-yunxiao-token";
    private static final String DEFAULT_SPACE_TYPE = "Project";
    private static final String CATEGORY_REQUIREMENT = "Req";
    private static final String CATEGORY_BUG = "Bug";
    private static final String DEFAULT_ORDER_BY = "gmtCreate";
    private static final String DEFAULT_SORT = "desc";
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_PER_PAGE = 100;
    private static final int MAX_PAGE = 100;
    private static final int ANALYSIS_THREAD_COUNT = 8;
    private static final ZoneId DEFAULT_ZONE = ZoneId.systemDefault();
    private static final Set<String> BACKEND_OWNER_NAMES = new HashSet<>(Arrays.asList("大和", "阿走"));
    private static final Set<String> FRONTEND_OWNER_NAMES = new HashSet<>(Arrays.asList("伏念", "格斯", "楚岚", "菲菲"));
    private static final Set<String> TEST_OWNER_NAMES = new HashSet<>(Arrays.asList("阿纲", "金水", "琪琪"));
    private static final ConcurrentHashMap<String, Map<String, Object>> REQUIREMENT_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, List<Object>> EFFORT_RECORD_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, List<Map<String, Object>>> RELATED_BUG_CACHE = new ConcurrentHashMap<>();

    @Autowired
    private RestTemplate restTemplate;

    /**
     * 搜索带实际工时的需求，供页面上半部分选择分析范围。
     */
    public Map<String, Object> searchRequirementWorkitems(Map<String, Object> params) {
        Results results = new Results();
        String domain = getDomain(params);
        String organizationId = getString(params, "organizationId");
        String token = getToken(params);
        String spaceId = getString(params, "spaceId");

        if (isBlank(organizationId)) {
            return failed(results, "organizationId不能为空");
        }
        if (isBlank(token)) {
            return failed(results, "云效个人访问令牌不能为空");
        }
        if (isBlank(spaceId)) {
            return failed(results, "spaceId不能为空");
        }

        try {
            HttpHeaders headers = buildHeaders(token);
            List<Map<String, Object>> requirements = searchWorkitems(domain, organizationId, headers, buildSearchWorkitemsBody(params));
            appendEffortRecords(requirements, domain, organizationId, headers, isForceRefresh(params));

            boolean onlyWithEffort = Boolean.parseBoolean(String.valueOf(getValue(params, "onlyWithEffort", true)));
            List<Map<String, Object>> filtered = new ArrayList<>();
            for (Map<String, Object> requirement : requirements) {
                List<Object> efforts = getList(requirement.get("effortRecords"));
                if (!onlyWithEffort || hasActualEffort(efforts)) {
                    filtered.add(requirement);
                }
            }
            filtered.sort(workitemCreateDescComparator());
            cacheRequirements(organizationId, filtered);
            if (isForceRefresh(params)) {
                buildRequirementBugMap(filtered, domain, organizationId, headers, true);
            }

            Map<String, Object> data = new HashMap<>();
            data.put("list", filtered);
            data.put("totalCount", filtered.size());
            data.put("page", parseInt(getValue(params, "page", DEFAULT_PAGE), DEFAULT_PAGE));
            data.put("perPage", parseInt(getValue(params, "perPage", DEFAULT_PER_PAGE), DEFAULT_PER_PAGE));
            results.setFlag("0");
            results.setData(data);
            return ResultUtils.jsonResult(results);
        } catch (Exception e) {
            LOGGER.error("搜索云效需求工作项失败", e);
            return failed(results, "搜索云效需求工作项失败: " + e.getMessage());
        }
    }

    /**
     * 根据选择的需求分析研发周期、测试周期和研发测试周期比。
     */
    public Map<String, Object> analyzeDevTestHealth(Map<String, Object> params) {
        Results results = new Results();
        String domain = getDomain(params);
        String organizationId = getString(params, "organizationId");
        String token = getToken(params);
        String spaceId = getString(params, "spaceId");

        if (isBlank(organizationId)) {
            return failed(results, "organizationId不能为空");
        }
        if (isBlank(token)) {
            return failed(results, "云效个人访问令牌不能为空");
        }
        if (isBlank(spaceId)) {
            return failed(results, "spaceId不能为空");
        }

        try {
            HttpHeaders headers = buildHeaders(token);
            boolean forceRefresh = isForceRefresh(params);
            List<Map<String, Object>> requirements = getAnalysisRequirements(domain, organizationId, headers, params);
            requirements.sort(workitemCreateDescComparator());

            Map<String, List<Map<String, Object>>> relatedBugMap = buildRequirementBugMap(requirements, domain, organizationId, headers, forceRefresh);
            List<Map<String, Object>> rows = analyzeRequirements(requirements, relatedBugMap, spaceId);
            Map<String, Object> data = new HashMap<>();
            data.put("list", rows);
            data.put("totalCount", rows.size());
            data.put("page", parseInt(getValue(params, "page", DEFAULT_PAGE), DEFAULT_PAGE));
            data.put("perPage", parseInt(getValue(params, "perPage", 10), 10));
            results.setFlag("0");
            results.setData(data);
            return ResultUtils.jsonResult(results);
        } catch (Exception e) {
            LOGGER.error("研发测试健康度分析失败", e);
            return failed(results, "研发测试健康度分析失败: " + e.getMessage());
        }
    }

    private List<Map<String, Object>> analyzeRequirements(List<Map<String, Object>> requirements, Map<String, List<Map<String, Object>>> relatedBugMap, String spaceId) {
        if (requirements.isEmpty()) {
            return new ArrayList<>();
        }
        int threadCount = Math.min(ANALYSIS_THREAD_COUNT, requirements.size());
        ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
        try {
            List<CompletableFuture<Map<String, Object>>> futures = new ArrayList<>();
            for (Map<String, Object> requirement : requirements) {
                futures.add(CompletableFuture.supplyAsync(() -> analyzeRequirement(requirement, relatedBugMap.get(getWorkitemId(requirement)), spaceId), executorService));
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            for (CompletableFuture<Map<String, Object>> future : futures) {
                rows.add(future.join());
            }
            return rows;
        } finally {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(10, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private Map<String, Object> analyzeRequirement(Map<String, Object> requirement, List<Map<String, Object>> relatedBugs, String spaceId) {
        List<Object> effortRecords = getList(requirement.get("effortRecords"));
        Map<String, Object> devPeriod = buildDevelopmentPeriod(effortRecords);
        if (relatedBugs == null) {
            relatedBugs = new ArrayList<>();
        }
        Map<String, Object> testPeriod = buildTestPeriod(relatedBugs);

        int devDays = parseInt(devPeriod.get("workDays"), 0);
        int testDays = parseInt(testPeriod.get("workDays"), 0);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("requirementId", getWorkitemSerialNumber(requirement));
        row.put("requirementIdentifier", getWorkitemId(requirement));
        row.put("requirementName", getStringValue(requirement.get("subject"), "-"));
        row.put("requirementStatus", getStatusName(requirement));
        row.put("gmtCreate", requirement.get("gmtCreate"));
        row.put("devPeriodText", buildPeriodText(devPeriod));
        row.put("testPeriodText", buildPeriodText(testPeriod));
        row.put("devTestRatio", buildRatioText(devDays, testDays));
        row.put("analysisReference", "健康");
        row.put("devPeriod", devPeriod);
        row.put("testPeriod", testPeriod);
        row.put("bugCount", relatedBugs.size());
        row.put("workitemUrl", buildWorkitemUrl(spaceId, getWorkitemId(requirement), "requirement"));
        return row;
    }

    private Map<String, Object> buildDevelopmentPeriod(List<Object> effortRecords) {
        List<Map<String, Object>> details = new ArrayList<>();
        Set<String> owners = new HashSet<>();
        BigDecimal totalHours = BigDecimal.ZERO;
        LocalDate minStart = null;
        LocalDate maxEnd = null;

        for (Object effortRecord : effortRecords) {
            Map<String, Object> record = asMap(effortRecord);
            if (record == null) {
                continue;
            }
            if (!isDevelopmentEffort(record)) {
                continue;
            }
            BigDecimal actualTime = toBigDecimal(record.get("actualTime"));
            if (actualTime.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            String ownerName = getUserName(record.get("owner"));
            LocalDate startDate = parseLocalDate(record.get("gmtStart"));
            LocalDate endDate = parseLocalDate(record.get("gmtEnd"));
            if (endDate == null) {
                endDate = startDate;
            }
            if (startDate == null) {
                startDate = endDate;
            }
            if (startDate != null) {
                minStart = minDate(minStart, startDate);
                maxEnd = maxDate(maxEnd, endDate);
            }
            owners.add(ownerName);
            totalHours = totalHours.add(actualTime);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("owner", ownerName);
            detail.put("role", getOwnerRole(ownerName));
            detail.put("actualTime", formatHours(actualTime));
            detail.put("workType", getStringValue(record.get("workType"), "-"));
            detail.put("startDate", formatDate(startDate));
            detail.put("endDate", formatDate(endDate));
            detail.put("dateRange", buildDateRangeText(startDate, endDate));
            detail.put("workDays", countWorkDays(startDate, endDate));
            details.add(detail);
        }

        return buildPeriodResult(owners.size(), totalHours, minStart, maxEnd, details);
    }

    private Map<String, Object> buildTestPeriod(List<Map<String, Object>> bugs) {
        Map<String, Map<String, Object>> creatorMap = new LinkedHashMap<>();
        Set<String> creators = new HashSet<>();
        LocalDate minStart = null;
        LocalDate maxEnd = null;

        for (Map<String, Object> bug : bugs) {
            String creatorName = getUserName(bug.get("creator"));
            LocalDate createDate = parseLocalDate(bug.get("gmtCreate"));
            if (createDate != null) {
                minStart = minDate(minStart, createDate);
                maxEnd = maxDate(maxEnd, createDate);
            }
            creators.add(creatorName);

            Map<String, Object> creatorDetail = creatorMap.get(creatorName);
            if (creatorDetail == null) {
                creatorDetail = new LinkedHashMap<>();
                creatorDetail.put("owner", creatorName);
                creatorDetail.put("bugCount", 0);
                creatorDetail.put("start", createDate);
                creatorDetail.put("end", createDate);
                creatorMap.put(creatorName, creatorDetail);
            }
            creatorDetail.put("bugCount", parseInt(creatorDetail.get("bugCount"), 0) + 1);
            creatorDetail.put("start", minDate((LocalDate) creatorDetail.get("start"), createDate));
            creatorDetail.put("end", maxDate((LocalDate) creatorDetail.get("end"), createDate));
        }

        List<Map<String, Object>> details = new ArrayList<>();
        for (Map<String, Object> item : creatorMap.values()) {
            LocalDate start = (LocalDate) item.get("start");
            LocalDate end = (LocalDate) item.get("end");
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("owner", item.get("owner"));
            detail.put("role", getTestOwnerRole(getStringValue(item.get("owner"), "")));
            detail.put("bugCount", item.get("bugCount"));
            detail.put("startDate", formatDate(start));
            detail.put("endDate", formatDate(end));
            detail.put("dateRange", buildDateRangeText(start, end));
            detail.put("workDays", countWorkDays(start, end));
            details.add(detail);
        }

        Map<String, Object> result = buildPeriodResult(creators.size(), BigDecimal.ZERO, minStart, maxEnd, details);
        result.put("bugCount", bugs.size());
        result.put("bugs", buildBugDetails(bugs));
        return result;
    }

    private List<Map<String, Object>> buildBugDetails(List<Map<String, Object>> bugs) {
        List<Map<String, Object>> bugDetails = new ArrayList<>();
        for (Map<String, Object> bug : bugs) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("bugId", getWorkitemSerialNumber(bug));
            detail.put("bugName", getStringValue(bug.get("subject"), "-"));
            detail.put("priority", getPriorityName(bug));
            detail.put("creator", getUserName(bug.get("creator")));
            detail.put("assignee", getUserName(bug.get("assignedTo")));
            detail.put("verifier", getUserName(bug.get("verifier")));
            detail.put("status", getStatusName(bug));
            detail.put("gmtCreate", bug.get("gmtCreate"));
            detail.put("createTime", formatDateTime(bug.get("gmtCreate")));
            detail.put("url", buildWorkitemUrl(getNestedString(bug, "space", "id"), getWorkitemId(bug), "bug"));
            bugDetails.add(detail);
        }
        return bugDetails;
    }

    private Map<String, Object> buildPeriodResult(int personCount, BigDecimal totalHours, LocalDate startDate, LocalDate endDate, List<Map<String, Object>> details) {
        int calendarDays = countDays(startDate, endDate);
        int restDays = countWeekendDays(startDate, endDate);
        int workDays = countWorkDays(startDate, endDate);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("personCount", personCount);
        result.put("workDays", workDays);
        result.put("calendarDays", calendarDays);
        result.put("restDays", restDays);
        result.put("startDate", formatDate(startDate));
        result.put("endDate", formatDate(endDate));
        result.put("dateRange", buildDateRangeText(startDate, endDate));
        result.put("totalHours", formatHours(totalHours));
        result.put("details", details);
        return result;
    }

    private String buildPeriodText(Map<String, Object> period) {
        int workDays = parseInt(period.get("workDays"), 0);
        String dateRange = getStringValue(period.get("dateRange"), "-");
        if (workDays <= 0) {
            return "0天（" + dateRange + "）";
        }
        return workDays + "天（" + dateRange + "）";
    }

    private String buildRatioText(int devDays, int testDays) {
        if (devDays <= 0 || testDays <= 0) {
            return "-";
        }
        int gcd = gcd(devDays, testDays);
        return (devDays / gcd) + "：" + (testDays / gcd);
    }

    private int gcd(int a, int b) {
        while (b != 0) {
            int temp = a % b;
            a = b;
            b = temp;
        }
        return Math.max(1, a);
    }

    private Map<String, List<Map<String, Object>>> buildRequirementBugMap(List<Map<String, Object>> requirements, String domain, String organizationId, HttpHeaders headers, boolean forceRefresh) {
        ConcurrentHashMap<String, ConcurrentHashMap<String, Map<String, Object>>> bugMap = new ConcurrentHashMap<>();
        for (Map<String, Object> requirement : requirements) {
            bugMap.put(getWorkitemId(requirement), new ConcurrentHashMap<>());
        }
        if (requirements.isEmpty()) {
            return new HashMap<>();
        }

        // 云效会在需求详情页同步展示关联缺陷，因此测试周期只按需求侧关联项里的 Bug 计算。
        for (Map<String, Object> requirement : requirements) {
            String requirementId = getWorkitemId(requirement);
            List<Map<String, Object>> bugs = forceRefresh ? null : getCachedRelatedBugs(organizationId, requirementId);
            if (bugs == null) {
                bugs = getRelatedBugs(requirement, domain, organizationId, headers);
                cacheRelatedBugs(organizationId, requirementId, bugs);
            }
            for (Map<String, Object> bug : bugs) {
                putRelatedBug(bugMap, getWorkitemId(requirement), bug);
            }
        }

        Map<String, List<Map<String, Object>>> result = new HashMap<>();
        for (Map.Entry<String, ConcurrentHashMap<String, Map<String, Object>>> entry : bugMap.entrySet()) {
            List<Map<String, Object>> bugs = new ArrayList<>(entry.getValue().values());
            bugs.sort(workitemCreateAscComparator());
            result.put(entry.getKey(), bugs);
        }
        return result;
    }

    private void cacheRequirements(String organizationId, List<Map<String, Object>> requirements) {
        for (Map<String, Object> requirement : requirements) {
            String requirementId = getWorkitemId(requirement);
            if (!isBlank(requirementId)) {
                REQUIREMENT_CACHE.put(buildCacheKey(organizationId, requirementId), new HashMap<>(requirement));
            }
        }
    }

    private Map<String, Object> getCachedRequirement(String organizationId, String requirementId) {
        Map<String, Object> cached = REQUIREMENT_CACHE.get(buildCacheKey(organizationId, requirementId));
        return cached == null ? null : new HashMap<>(cached);
    }

    private void cacheRelatedBugs(String organizationId, String requirementId, List<Map<String, Object>> bugs) {
        List<Map<String, Object>> copiedBugs = new ArrayList<>();
        for (Map<String, Object> bug : bugs) {
            copiedBugs.add(new HashMap<>(bug));
        }
        RELATED_BUG_CACHE.put(buildCacheKey(organizationId, requirementId), copiedBugs);
    }

    private List<Map<String, Object>> getCachedRelatedBugs(String organizationId, String requirementId) {
        List<Map<String, Object>> cached = RELATED_BUG_CACHE.get(buildCacheKey(organizationId, requirementId));
        if (cached == null) {
            return null;
        }
        List<Map<String, Object>> copiedBugs = new ArrayList<>();
        for (Map<String, Object> bug : cached) {
            copiedBugs.add(new HashMap<>(bug));
        }
        return copiedBugs;
    }

    private String buildCacheKey(String organizationId, String workitemId) {
        return organizationId + ":" + workitemId;
    }

    private void putRelatedBug(ConcurrentHashMap<String, ConcurrentHashMap<String, Map<String, Object>>> bugMap, String requirementId, Map<String, Object> bug) {
        if (isBlank(requirementId) || bug == null) {
            return;
        }
        bugMap.computeIfAbsent(requirementId, key -> new ConcurrentHashMap<>()).put(getWorkitemId(bug), new HashMap<>(bug));
    }

    private List<Map<String, Object>> getRelatedBugs(Map<String, Object> requirement, String domain, String organizationId, HttpHeaders headers) {
        LinkedHashMap<String, Map<String, Object>> bugMap = new LinkedHashMap<>();
        String requirementId = getWorkitemId(requirement);
        for (Object relationObject : listRelationRecords(domain, organizationId, headers, getWorkitemId(requirement))) {
            Map<String, Object> relation = asMap(relationObject);
            if (relation == null) {
                continue;
            }
            String resourceType = getStringValue(relation.get("resourceType"), "");
            if (!CATEGORY_BUG.equalsIgnoreCase(resourceType) && !"WORKITEM".equalsIgnoreCase(resourceType)) {
                continue;
            }
            String resourceId = getRelatedWorkitemId(relation, requirementId);
            if (isBlank(resourceId)) {
                continue;
            }
            Map<String, Object> workitem;
            try {
                workitem = getWorkitem(domain, organizationId, headers, resourceId);
            } catch (Exception ignored) {
                continue;
            }
            if (workitem != null && (CATEGORY_BUG.equalsIgnoreCase(resourceType) || isBugWorkitem(workitem))) {
                bugMap.put(getWorkitemId(workitem), workitem);
            }
        }
        List<Map<String, Object>> bugs = new ArrayList<>(bugMap.values());
        bugs.sort(workitemCreateAscComparator());
        return bugs;
    }

    private String getRelatedWorkitemId(Map<String, Object> relation, String currentWorkitemId) {
        List<Object> candidates = new ArrayList<>();
        candidates.add(relation.get("resourceId"));
        candidates.add(relation.get("targetId"));
        candidates.add(relation.get("workitemId"));
        candidates.add(relation.get("relatedWorkitemId"));
        candidates.add(relation.get("objectId"));
        candidates.add(relation.get("sourceId"));
        collectNestedWorkitemIdCandidates(candidates, relation.get("resource"));
        collectNestedWorkitemIdCandidates(candidates, relation.get("target"));
        collectNestedWorkitemIdCandidates(candidates, relation.get("workitem"));
        collectNestedWorkitemIdCandidates(candidates, relation.get("relatedWorkitem"));
        collectNestedWorkitemIdCandidates(candidates, relation.get("source"));
        for (Object candidateObject : candidates) {
            String candidate = getStringValue(candidateObject, "");
            if (!isBlank(candidate) && !candidate.equals(currentWorkitemId)) {
                return candidate;
            }
        }
        return "";
    }

    private void collectNestedWorkitemIdCandidates(List<Object> candidates, Object value) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            candidates.add(map.get("id"));
            candidates.add(map.get("identifier"));
        }
    }

    private List<Map<String, Object>> getAnalysisRequirements(String domain, String organizationId, HttpHeaders headers, Map<String, Object> params) {
        boolean forceRefresh = isForceRefresh(params);
        List<String> selectedIds = getStringList(params.get("requirementIds"));
        if (!selectedIds.isEmpty() && !selectedIds.contains("ALL")) {
            List<Map<String, Object>> requirements = new ArrayList<>();
            for (String requirementId : selectedIds) {
                Map<String, Object> requirement = forceRefresh ? null : getCachedRequirement(organizationId, requirementId);
                if (requirement == null) {
                    requirement = getWorkitem(domain, organizationId, headers, requirementId);
                }
                if (requirement != null) {
                    requirements.add(requirement);
                }
            }
            appendEffortRecords(requirements, domain, organizationId, headers, forceRefresh);
            cacheRequirements(organizationId, requirements);
            return requirements;
        }

        List<Map<String, Object>> requirements = searchWorkitems(domain, organizationId, headers, buildSearchWorkitemsBody(params));
        appendEffortRecords(requirements, domain, organizationId, headers, forceRefresh);
        List<Map<String, Object>> filtered = filterSelectedRequirements(requirements, params);
        cacheRequirements(organizationId, filtered);
        return filtered;
    }

    private void appendEffortRecords(List<Map<String, Object>> workitems, String domain, String organizationId, HttpHeaders headers, boolean forceRefresh) {
        if (workitems.isEmpty()) {
            return;
        }
        int threadCount = Math.min(ANALYSIS_THREAD_COUNT, workitems.size());
        ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
        try {
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (Map<String, Object> workitem : workitems) {
                futures.add(CompletableFuture.runAsync(() -> workitem.put("effortRecords", listEffortRecords(domain, organizationId, headers, getWorkitemId(workitem), forceRefresh)), executorService));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        } finally {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(10, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private List<Object> listEffortRecords(String domain, String organizationId, HttpHeaders headers, String workitemId, boolean forceRefresh) {
        if (isBlank(workitemId)) {
            return new ArrayList<>();
        }
        String cacheKey = organizationId + ":effort:" + workitemId;
        List<Object> cached = forceRefresh ? null : EFFORT_RECORD_CACHE.get(cacheKey);
        if (cached != null) {
            return new ArrayList<>(cached);
        }
        String url = UriComponentsBuilder.newInstance()
                .scheme("https")
                .host(domain)
                .path(LIST_EFFORT_RECORDS_PATH)
                .buildAndExpand(organizationId, workitemId)
                .toUriString();
        HttpEntity<Object> requestEntity = new HttpEntity<>(headers);
        ResponseEntity<Object> response = restTemplate.exchange(url, HttpMethod.GET, requestEntity, Object.class);
        List<Object> records = parseListBody(response.getBody());
        EFFORT_RECORD_CACHE.put(cacheKey, records);
        return new ArrayList<>(records);
    }

    private List<Object> listRelationRecords(String domain, String organizationId, HttpHeaders headers, String workitemId) {
        if (isBlank(workitemId)) {
            return new ArrayList<>();
        }
        String url = UriComponentsBuilder.newInstance()
                .scheme("https")
                .host(domain)
                .path(LIST_RELATION_RECORDS_PATH)
                .queryParam("relationType", "ASSOCIATED")
                .buildAndExpand(organizationId, workitemId)
                .toUriString();
        HttpEntity<Object> requestEntity = new HttpEntity<>(headers);
        ResponseEntity<Object> response = restTemplate.exchange(url, HttpMethod.GET, requestEntity, Object.class);
        return parseListBody(response.getBody());
    }

    private Map<String, Object> getWorkitem(String domain, String organizationId, HttpHeaders headers, String workitemId) {
        if (isBlank(workitemId)) {
            return null;
        }
        String url = UriComponentsBuilder.newInstance()
                .scheme("https")
                .host(domain)
                .path(GET_WORKITEM_PATH)
                .buildAndExpand(organizationId, workitemId)
                .toUriString();
        HttpEntity<Object> requestEntity = new HttpEntity<>(headers);
        ResponseEntity<Object> response = restTemplate.exchange(url, HttpMethod.GET, requestEntity, Object.class);
        Map<String, Object> workitem = asMap(response.getBody());
        if (workitem != null) {
            return new HashMap<>(workitem);
        }
        return null;
    }

    private List<Map<String, Object>> searchWorkitems(String domain, String organizationId, HttpHeaders headers, Map<String, Object> requestBody) {
        String url = UriComponentsBuilder.newInstance()
                .scheme("https")
                .host(domain)
                .path(SEARCH_WORKITEMS_PATH)
                .buildAndExpand(organizationId)
                .toUriString();

        int page = parseInt(requestBody.get("page"), DEFAULT_PAGE);
        int perPage = parseInt(requestBody.get("perPage"), DEFAULT_PER_PAGE);
        List<Map<String, Object>> allList = new ArrayList<>();
        for (int currentPage = page; currentPage < page + MAX_PAGE; currentPage++) {
            Map<String, Object> pageBody = new HashMap<>(requestBody);
            pageBody.put("page", currentPage);
            pageBody.put("perPage", perPage);
            HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(pageBody, headers);
            ResponseEntity<Object> response = restTemplate.exchange(url, HttpMethod.POST, requestEntity, Object.class);
            List<Object> list = parseListBody(response.getBody());
            for (Object item : list) {
                Map<String, Object> workitem = asMap(item);
                if (workitem != null) {
                    allList.add(workitem);
                }
            }
            if (list.size() < perPage) {
                break;
            }
        }
        return allList;
    }

    private Map<String, Object> buildSearchWorkitemsBody(Map<String, Object> params) {
        Map<String, Object> body = new HashMap<>();
        body.put("category", CATEGORY_REQUIREMENT);
        body.put("conditions", getStringValue(getValue(params, "conditions", ""), ""));
        body.put("orderBy", getValue(params, "orderBy", DEFAULT_ORDER_BY));
        body.put("page", getValue(params, "page", DEFAULT_PAGE));
        body.put("perPage", getValue(params, "perPage", DEFAULT_PER_PAGE));
        body.put("sort", getValue(params, "sort", DEFAULT_SORT));
        body.put("spaceId", getValue(params, "spaceId", ""));
        body.put("spaceType", getValue(params, "spaceType", DEFAULT_SPACE_TYPE));
        return body;
    }

    private List<Map<String, Object>> filterSelectedRequirements(List<Map<String, Object>> requirements, Map<String, Object> params) {
        List<String> selectedIds = getStringList(params.get("requirementIds"));
        if (selectedIds.isEmpty() || selectedIds.contains("ALL")) {
            List<Map<String, Object>> filtered = new ArrayList<>();
            for (Map<String, Object> requirement : requirements) {
                if (hasActualEffort(getList(requirement.get("effortRecords")))) {
                    filtered.add(requirement);
                }
            }
            return filtered;
        }
        Set<String> idSet = new HashSet<>(selectedIds);
        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Map<String, Object> requirement : requirements) {
            if (idSet.contains(getWorkitemId(requirement)) || idSet.contains(getWorkitemSerialNumber(requirement))) {
                filtered.add(requirement);
            }
        }
        return filtered;
    }

    private boolean hasActualEffort(List<Object> records) {
        for (Object recordObject : records) {
            if (recordObject instanceof Map && toBigDecimal(((Map<?, ?>) recordObject).get("actualTime")).compareTo(BigDecimal.ZERO) > 0) {
                return true;
            }
        }
        return false;
    }

    private boolean isDevelopmentEffort(Map<String, Object> record) {
        String workType = getStringValue(record.get("workType"), "");
        return workType.contains("研发") || workType.contains("开发");
    }

    private boolean isBugWorkitem(Map<String, Object> workitem) {
        String categoryId = getStringValue(workitem.get("categoryId"), "");
        String typeName = getNestedString(workitem, "workitemType", "name");
        return CATEGORY_BUG.equalsIgnoreCase(categoryId) || "缺陷".equals(typeName);
    }

    private Comparator<Map<String, Object>> workitemCreateDescComparator() {
        return (a, b) -> compareDateTime(b.get("gmtCreate"), a.get("gmtCreate"));
    }

    private Comparator<Map<String, Object>> workitemCreateAscComparator() {
        return (a, b) -> compareDateTime(a.get("gmtCreate"), b.get("gmtCreate"));
    }

    private int compareDateTime(Object left, Object right) {
        long leftValue = parseEpochMillis(left);
        long rightValue = parseEpochMillis(right);
        return Long.compare(leftValue, rightValue);
    }

    private int countDays(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            return 0;
        }
        return (int) ChronoUnit.DAYS.between(startDate, endDate) + 1;
    }

    private int countWeekendDays(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            return 0;
        }
        int count = 0;
        LocalDate current = startDate;
        while (!current.isAfter(endDate)) {
            int day = current.getDayOfWeek().getValue();
            if (day == 6 || day == 7) {
                count++;
            }
            current = current.plusDays(1);
        }
        return count;
    }

    private int countWorkDays(LocalDate startDate, LocalDate endDate) {
        int calendarDays = countDays(startDate, endDate);
        if (calendarDays == 0) {
            return 0;
        }
        return Math.max(1, calendarDays - countWeekendDays(startDate, endDate));
    }

    private LocalDate parseLocalDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return Instant.ofEpochMilli(((Number) value).longValue()).atZone(DEFAULT_ZONE).toLocalDate();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Instant.ofEpochMilli(Long.parseLong(text)).atZone(DEFAULT_ZONE).toLocalDate();
        } catch (NumberFormatException ignored) {
        }
        String normalized = text.replace("/", "-").replace(".", "-");
        if (normalized.length() >= 10) {
            String datePart = normalized.substring(0, 10);
            try {
                return LocalDate.parse(datePart, DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            } catch (DateTimeParseException ignored) {
            }
        }
        try {
            return LocalDateTime.parse(normalized, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).toLocalDate();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return Instant.parse(text).atZone(DEFAULT_ZONE).toLocalDate();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private long parseEpochMillis(Object value) {
        if (value == null) {
            return 0L;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ignored) {
        }
        LocalDate date = parseLocalDate(text);
        return date == null ? 0L : date.atStartOfDay(DEFAULT_ZONE).toInstant().toEpochMilli();
    }

    private String formatDate(LocalDate date) {
        if (date == null) {
            return "-";
        }
        return date.getMonthValue() + "." + date.getDayOfMonth();
    }

    private String formatDateTime(Object value) {
        LocalDateTime dateTime = parseLocalDateTime(value);
        if (dateTime == null) {
            return "-";
        }
        return dateTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
    }

    private LocalDateTime parseLocalDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return Instant.ofEpochMilli(((Number) value).longValue()).atZone(DEFAULT_ZONE).toLocalDateTime();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Instant.ofEpochMilli(Long.parseLong(text)).atZone(DEFAULT_ZONE).toLocalDateTime();
        } catch (NumberFormatException ignored) {
        }
        String normalized = text.replace("/", "-").replace(".", "-");
        try {
            return LocalDateTime.parse(normalized, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (DateTimeParseException ignored) {
        }
        try {
            return Instant.parse(text).atZone(DEFAULT_ZONE).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        LocalDate date = parseLocalDate(text);
        return date == null ? null : date.atStartOfDay();
    }

    private String buildDateRangeText(LocalDate start, LocalDate end) {
        if (start == null && end == null) {
            return "-";
        }
        if (start == null) {
            return formatFullDate(end);
        }
        if (end == null || start.equals(end)) {
            return formatFullDate(start);
        }
        return formatFullDate(start) + "至" + formatFullDate(end);
    }

    private String formatFullDate(LocalDate date) {
        if (date == null) {
            return "-";
        }
        return date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
    }

    private LocalDate minDate(LocalDate left, LocalDate right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isBefore(right) ? left : right;
    }

    private LocalDate maxDate(LocalDate left, LocalDate right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isAfter(right) ? left : right;
    }

    private String getStatusName(Map<String, Object> workitem) {
        String displayName = getNestedString(workitem, "status", "displayName");
        if (!isBlank(displayName)) {
            return displayName;
        }
        return getNestedString(workitem, "status", "name");
    }

    private String getPriorityName(Map<String, Object> workitem) {
        for (Object fieldObject : getList(workitem.get("customFieldValues"))) {
            Map<String, Object> field = asMap(fieldObject);
            if (field == null) {
                continue;
            }
            String fieldId = getStringValue(field.get("fieldId"), "");
            String fieldName = getStringValue(field.get("fieldName"), "");
            if (!"priority".equals(fieldId) && !"优先级".equals(fieldName)) {
                continue;
            }
            for (Object valueObject : getList(field.get("values"))) {
                if (valueObject instanceof Map) {
                    Map<?, ?> valueMap = (Map<?, ?>) valueObject;
                    Object displayValue = valueMap.get("displayValue");
                    if (displayValue == null) {
                        displayValue = valueMap.get("name");
                    }
                    if (displayValue == null) {
                        displayValue = valueMap.get("value");
                    }
                    if (displayValue != null) {
                        return String.valueOf(displayValue);
                    }
                } else if (valueObject != null) {
                    return String.valueOf(valueObject);
                }
            }
        }
        return "-";
    }

    private String getWorkitemId(Map<String, Object> workitem) {
        String id = getStringValue(workitem.get("id"), "");
        if (isBlank(id)) {
            id = getStringValue(workitem.get("identifier"), "");
        }
        return id;
    }

    private String getWorkitemSerialNumber(Map<String, Object> workitem) {
        String serialNumber = getStringValue(workitem.get("serialNumber"), "");
        return isBlank(serialNumber) ? getWorkitemId(workitem) : serialNumber;
    }

    private String buildWorkitemUrl(String spaceId, String workitemId, String type) {
        if (isBlank(spaceId) || isBlank(workitemId)) {
            return "";
        }
        String path = "requirement".equals(type) ? "req" : type;
        return "https://devops.aliyun.com/projex/project/" + spaceId + "/" + path + "#openWorkitemIdentifier=" + workitemId;
    }

    private String getOwnerRole(String ownerName) {
        if (BACKEND_OWNER_NAMES.contains(ownerName)) {
            return "后端";
        }
        if (FRONTEND_OWNER_NAMES.contains(ownerName)) {
            return "前端";
        }
        return "其他";
    }

    private String getTestOwnerRole(String ownerName) {
        if (TEST_OWNER_NAMES.contains(ownerName)) {
            return "测试";
        }
        return "其他";
    }

    private String getUserName(Object userObject) {
        if (userObject instanceof Map) {
            Object name = ((Map<?, ?>) userObject).get("name");
            if (name != null) {
                return String.valueOf(name);
            }
        }
        return "-";
    }

    private String getNestedString(Map<String, Object> map, String objectKey, String valueKey) {
        Object object = map.get(objectKey);
        if (object instanceof Map) {
            Object value = ((Map<?, ?>) object).get(valueKey);
            return getStringValue(value, "");
        }
        return "";
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private String formatHours(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private HttpHeaders buildHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(YUNXIAO_TOKEN_HEADER, token);
        return headers;
    }

    private List<Object> parseListBody(Object body) {
        if (body instanceof List) {
            return asObjectList(body);
        }
        if (body instanceof Map) {
            Object list = ((Map<?, ?>) body).get("list");
            if (list instanceof List) {
                return asObjectList(list);
            }
            Object data = ((Map<?, ?>) body).get("data");
            if (data instanceof List) {
                return asObjectList(data);
            }
        }
        return new ArrayList<>();
    }

    private List<Object> getList(Object value) {
        return value instanceof List ? asObjectList(value) : new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    @SuppressWarnings("unchecked")
    private List<Object> asObjectList(Object value) {
        return value instanceof List ? (List<Object>) value : new ArrayList<>();
    }

    private List<String> getStringList(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
        } else if (value != null && !isBlank(String.valueOf(value))) {
            result.add(String.valueOf(value));
        }
        return result;
    }

    private Map<String, Object> failed(Results results, String message) {
        results.setFlag("1");
        results.setData(message);
        return ResultUtils.jsonResult(results);
    }

    private String getDomain(Map<String, Object> params) {
        String domain = getString(params, "domain");
        return isBlank(domain) ? DEFAULT_DOMAIN : domain;
    }

    private String getToken(Map<String, Object> params) {
        String token = getString(params, "token");
        if (isBlank(token)) {
            token = getString(params, "yunxiaoToken");
        }
        return token;
    }

    private Object getValue(Map<String, Object> params, String key, Object defaultValue) {
        if (params == null) {
            return defaultValue;
        }
        Object value = params.get(key);
        return value == null ? defaultValue : value;
    }

    private boolean isForceRefresh(Map<String, Object> params) {
        return Boolean.parseBoolean(String.valueOf(getValue(params, "forceRefresh", true)));
    }

    private String getString(Map<String, Object> params, String key) {
        if (params == null) {
            return null;
        }
        Object value = params.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String getStringValue(Object value, String defaultValue) {
        return value == null ? defaultValue : String.valueOf(value);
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

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
