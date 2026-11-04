package com.qtech.zhimian;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.conversation.service.ConversationDispatchLeaseService;
import com.qtech.zhimian.conversation.service.ConversationEventStore;
import com.qtech.zhimian.conversation.web.AgentEvent;
import com.qtech.zhimian.conversation.web.AgentEventType;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** 仅在 Docker 可用且显式开启时执行，避免常规单元测试依赖本机容器环境。 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.autoconfigure.exclude=")
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named = "ZHIMIAN_RUN_DOCKER_E2E", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class E2eWorkflowIntegrationTest {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("zhimian")
            .withUsername("zhimian")
            .withPassword("zhimian_dev");

    @Autowired private TestRestTemplate rest;
    @Autowired private DataSource dataSource;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private ConversationDispatchLeaseService dispatchLeases;
    @Autowired private ConversationEventStore eventStore;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("ZHIMIAN_JWT_SECRET", () -> "demo-jwt-secret-must-be-at-least-thirty-two-bytes");
    }

    @BeforeAll
    void createSchema() throws Exception {
        Path sqlDirectory = Path.of("..", "docs", "sql").toAbsolutePath();
        try (var connection = dataSource.getConnection()) {
            for (String script : List.of(
                    "init-schema.sql",
                    "add-job-research-log.sql",
                    "add-conversation-chat.sql",
                    "add-conversation-message-idempotency.sql",
                    "add-conversation-message-job-task.sql",
                    "add-conversation-session-idempotency.sql",
                    "add-conversation-message-dispatch-lease.sql",
                    "add-conversation-message-dispatch-lease-token.sql",
                    "add-interview-conversation-source.sql")) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(sqlDirectory.resolve(script)));
            }
        }
    }

    @Test
    void manualDispatchLeaseUpgradeAddsTheFencingTokenColumn() {
        Integer columns = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = 'conversation_message' "
                        + "AND column_name = 'dispatch_lease_token'",
                Integer.class);

        assertThat(columns).isEqualTo(1);
    }

    @Test
    void conversationCreationIsCaseSensitiveAndConcurrentRetriesRestoreTheCommittedWinner() throws Exception {
        String token = register("conversation_" + System.nanoTime());
        Map<String, Object> upper = conversationData(post(token, "/conversations", Map.of(
                "message", "我想在青岛找 Java 后端岗位", "idempotencyKey", "Create-A")));
        Map<String, Object> lower = conversationData(post(token, "/conversations", Map.of(
                "message", "我想在青岛找 Java 后端岗位", "idempotencyKey", "create-a")));
        assertThat(lower.get("sessionId")).isNotEqualTo(upper.get("sessionId"));

        var callers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var first = callers.submit(() -> {
                start.await();
                return conversationData(post(token, "/conversations", Map.of(
                        "message", "我想在青岛找 Java 后端岗位", "idempotencyKey", "same-key")));
            });
            var second = callers.submit(() -> {
                start.await();
                return conversationData(post(token, "/conversations", Map.of(
                        "message", "我想在青岛找 Java 后端岗位", "idempotencyKey", "same-key")));
            });
            start.countDown();

            Map<String, Object> firstResult = first.get(10, TimeUnit.SECONDS);
            Map<String, Object> secondResult = second.get(10, TimeUnit.SECONDS);
            assertThat(secondResult.get("sessionId")).isEqualTo(firstResult.get("sessionId"));
            assertThat(secondResult.get("runId")).isEqualTo(firstResult.get("runId"));
            long conversationId = ((Number) firstResult.get("sessionId")).longValue();
            String runId = String.valueOf(firstResult.get("runId"));
            awaitDispatchCompleted(conversationId, runId);

            jdbc.update("UPDATE conversation_message SET dispatch_status = 'PENDING', dispatch_lease_token = NULL, "
                            + "dispatch_lease_until = NULL "
                            + "WHERE conversation_id = ? AND run_id = ?",
                    conversationId, runId);
            String ownerA = dispatchLeases.claim(conversationId, runId);
            assertThat(ownerA).isNotBlank();
            assertThat(dispatchLeases.claim(conversationId, runId)).isNull();
            jdbc.update("UPDATE conversation_message SET dispatch_lease_until = ? "
                            + "WHERE conversation_id = ? AND run_id = ?",
                    java.sql.Timestamp.from(Instant.now().minusSeconds(1)), conversationId, runId);
            assertThat(dispatchLeases.renew(conversationId, runId, ownerA)).isFalse();
            assertThat(dispatchLeases.complete(conversationId, runId, ownerA)).isFalse();
            assertThat(dispatchLeases.release(conversationId, runId, ownerA)).isFalse();
            String ownerB = dispatchLeases.claim(conversationId, runId);
            assertThat(ownerB).isNotBlank().isNotEqualTo(ownerA);
            assertThat(dispatchLeases.renew(conversationId, runId, ownerA)).isFalse();
            assertThat(dispatchLeases.complete(conversationId, runId, ownerA)).isFalse();
            assertThat(dispatchLeases.release(conversationId, runId, ownerA)).isFalse();
            assertThat(eventStore.appendIfLeaseOwned(conversationId,
                    AgentEvent.messageDelta(runId, 0, "stale"), ownerA)).isNull();
            assertThat(eventStore.appendIfLeaseOwned(conversationId,
                    AgentEvent.done(runId, 0, "complete", "Done", "Done", null), ownerA)).isNull();
            Instant futureLease = Instant.now().plusSeconds(10 * 60);
            jdbc.update("UPDATE conversation_message SET dispatch_lease_until = ? "
                            + "WHERE conversation_id = ? AND run_id = ?",
                    java.sql.Timestamp.from(futureLease), conversationId, runId);
            assertThat(dispatchLeases.renew(conversationId, runId, ownerB)).isTrue();
            Instant monotonicLease = jdbc.queryForObject(
                    "SELECT dispatch_lease_until FROM conversation_message "
                            + "WHERE conversation_id = ? AND run_id = ?",
                    (resultSet, row) -> resultSet.getTimestamp(1).toInstant(), conversationId, runId);
            assertThat(monotonicLease).isAfterOrEqualTo(futureLease.minusMillis(1));
            var renewers = Executors.newFixedThreadPool(2);
            CountDownLatch renewStart = new CountDownLatch(1);
            try {
                var firstRenew = renewers.submit(() -> {
                    renewStart.await();
                    return dispatchLeases.renew(conversationId, runId, ownerB);
                });
                var secondRenew = renewers.submit(() -> {
                    renewStart.await();
                    return dispatchLeases.renew(conversationId, runId, ownerB);
                });
                renewStart.countDown();
                assertThat(firstRenew.get(10, TimeUnit.SECONDS)).isTrue();
                assertThat(secondRenew.get(10, TimeUnit.SECONDS)).isTrue();
                Instant leaseUntil = jdbc.queryForObject(
                        "SELECT dispatch_lease_until FROM conversation_message "
                                + "WHERE conversation_id = ? AND run_id = ?",
                        (resultSet, row) -> resultSet.getTimestamp(1).toInstant(), conversationId, runId);
                assertThat(leaseUntil).isAfter(Instant.now().plusSeconds(4 * 60));
            } finally {
                renewers.shutdownNow();
            }

            jdbc.update("UPDATE conversation_message SET dispatch_lease_until = ? "
                            + "WHERE conversation_id = ? AND run_id = ?",
                    java.sql.Timestamp.from(Instant.now().minusSeconds(1)), conversationId, runId);
            String ownerC = dispatchLeases.claim(conversationId, runId);
            assertThat(ownerC).isNotBlank().isNotEqualTo(ownerB);
            assertThat(dispatchLeases.complete(conversationId, runId, ownerC)).isTrue();
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void userCanPrepareAndStartInterviewWithoutSavingResume() throws Exception {
        String username = "demo_" + System.nanoTime();
        String token = register(username);

        Map<String, Object> conversation = conversationData(post(token, "/conversations", Map.of(
                "message", "我叫演示同学，邮箱 demo@example.com，想在青岛应聘 Java 后端实习岗，"
                        + "熟悉 Java、Spring Boot 和 MySQL，做过校园预约系统。",
                "idempotencyKey", "demo-main-flow")));
        long conversationId = ((Number) conversation.get("sessionId")).longValue();
        String runId = String.valueOf(conversation.get("runId"));
        assertThat(conversation.get("jobResearchTaskId")).isInstanceOf(Number.class);
        long taskId = ((Number) conversation.get("jobResearchTaskId")).longValue();
        assertThat(conversation.get("resumeId")).isNull();

        awaitDispatchCompleted(conversationId, runId);
        List<AgentEvent> events = eventStore.replay(conversationId, runId, 0);
        assertThat(events).extracting(AgentEvent::type)
                .contains(AgentEventType.RESULT_CARD, AgentEventType.DONE);
        AgentEvent resultCard = events.stream()
                .filter(event -> event.type() == AgentEventType.RESULT_CARD)
                .findFirst()
                .orElseThrow();
        assertThat(resultCard.payload()).isInstanceOf(Map.class);
        assertThat((Map<?, ?>) resultCard.payload()).containsKeys(
                "mode", "requiredSkills", "preferredSkills", "marketKeywords", "summary");

        Map<String, Object> task = awaitSucceeded(token, taskId);
        assertThat(task.get("status")).isEqualTo("SUCCEEDED");

        Map<String, Object> interview = conversationData(post(token, "/interviews", Map.of(
                "conversationId", conversationId, "jobResearchTaskId", taskId)));
        long interviewId = ((Number) interview.get("id")).longValue();
        assertThat(interview.get("resumeId")).isNull();
        assertThat(interview.get("conversationId")).isEqualTo(conversationId);
        assertThat(interview.get("status")).isEqualTo("IN_PROGRESS");

        Map<String, Object> answer = conversationData(post(token, "/interviews/" + interviewId + "/answers", Map.of(
                "answer", "我负责预约接口和 MySQL 数据建模，并用事务避免同一时段被重复预约。")));
        assertThat(answer.get("evaluatedTurn")).isNotNull();
        assertThat(answer.get("nextTurn")).isNotNull();
    }

    private String register(String username) {
        Map<String, Object> response = post(null, "/auth/register", Map.of("username", username, "password", "Password123"));
        return String.valueOf(data(response).get("token"));
    }

    private Map<String, Object> awaitSucceeded(String token, long taskId) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        Map<String, Object> task;
        do {
            task = data(get(token, "/job-researches/" + taskId));
            if (!List.of("PENDING", "RUNNING").contains(task.get("status"))) {
                return task;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        return task;
    }

    private Map<String, Object> get(String token, String path) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return decode(rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class).getBody());
    }

    private Map<String, Object> post(String token, String path, Map<String, Object> body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return decode(rest.postForObject(path, new HttpEntity<>(body, headers), String.class));
    }

    private Map<String, Object> decode(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取端到端接口响应", exception);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(Map<String, Object> response) {
        assertThat(response.get("code")).isEqualTo("OK");
        return (Map<String, Object>) response.get("data");
    }

    private long id(Map<String, Object> response) {
        return ((Number) data(response).get("id")).longValue();
    }

    private void awaitDispatchCompleted(long conversationId, String runId) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            String status = jdbc.queryForObject("SELECT dispatch_status FROM conversation_message "
                    + "WHERE conversation_id = ? AND run_id = ?", String.class, conversationId, runId);
            if ("COMPLETED".equals(status)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Conversation dispatch did not complete before the lease assertion");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> conversationData(Map<String, Object> response) {
        assertThat(response.get("code")).isEqualTo("SUCCESS");
        return (Map<String, Object>) response.get("data");
    }
}
