package com.jaycodesx.mortgage.infrastructure.admin;

import com.jaycodesx.mortgage.infrastructure.security.UserTokenAuthorizationService;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;

import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminOperationsControllerTest {

    @Test
    void returnsProductListForAdmin() {
        UserTokenAuthorizationService authService = mock(UserTokenAuthorizationService.class);
        AdminMetricsClientService clientService = mock(AdminMetricsClientService.class);
        AdminReportService reportService = mock(AdminReportService.class);
        doNothing().when(authService).requireAdminUser("Bearer token");
        when(clientService.fetchProducts()).thenReturn(List.of(new AdminPricingProductResponseDto(1L, "FANNIE_MAE", "Fannie Mae", "CONVENTIONAL", 30, "CONVENTIONAL_30",
                        "Fannie Mae Conventional 30 Fixed", new BigDecimal("6.7500"), true, null, null, 2, 0)));

        ResponseEntity<List<AdminPricingProductResponseDto>> response = new AdminOperationsController(authService, clientService, reportService)
                .getProducts("Bearer token")
                .block();

        assertThat(response).isNotNull();
        assertThat(response.getBody()).hasSize(1);
    }

    @Test
    void returnsReportForAdmin() {
        UserTokenAuthorizationService authService = mock(UserTokenAuthorizationService.class);
        AdminMetricsClientService clientService = mock(AdminMetricsClientService.class);
        AdminReportService reportService = mock(AdminReportService.class);
        doNothing().when(authService).requireAdminUser("Bearer token");
        AdminReportQueryDto query = new AdminReportQueryDto("PRODUCTS", "", false, "", null, null, "");
        when(reportService.runReport(query)).thenReturn(new AdminReportResponseDto("Pricing products", List.of("id"), List.of(Map.of("id", 1)), 1));

        ResponseEntity<AdminReportResponseDto> response = new AdminOperationsController(authService, clientService, reportService)
                .queryReport("Bearer token", query)
                .block();

        assertThat(response).isNotNull();
        assertThat(response.getBody().totalRows()).isEqualTo(1);
    }

    @Test
    void catalogRequestsAreForwardedToPricingServiceForAnAdmin() {
        UserTokenAuthorizationService authService = mock(UserTokenAuthorizationService.class);
        AdminMetricsClientService clientService = mock(AdminMetricsClientService.class);
        doNothing().when(authService).requireAdminUser("Bearer token");
        ObjectNode terms = JsonNodeFactory.instance.objectNode().put("maxLtv", 90).put("minCreditScore", 680);
        ObjectNode created = JsonNodeFactory.instance.objectNode().put("id", 31).put("versionNumber", 3).put("status", "SCHEDULED");
        when(clientService.pricingCatalog(HttpMethod.POST, "/products/7/terms-versions", terms)).thenReturn(created);
        when(clientService.pricingCatalog(HttpMethod.GET, "/investors", null))
                .thenReturn(JsonNodeFactory.instance.arrayNode().add(JsonNodeFactory.instance.objectNode().put("code", "FANNIE_MAE")));
        AdminOperationsController controller = new AdminOperationsController(authService, clientService, mock(AdminReportService.class));

        ResponseEntity<JsonNode> saved = controller.createTermsVersion("Bearer token", 7L, terms).block();
        assertThat(saved.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(saved.getBody().get("versionNumber").asInt()).isEqualTo(3);

        ResponseEntity<JsonNode> investors = controller.getInvestors("Bearer token").block();
        assertThat(investors.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(investors.getBody().get(0).get("code").asText()).isEqualTo("FANNIE_MAE");
    }

    @Test
    void aRequestPricingServiceRejectsComesBackWithItsStatusAndMessage() {
        UserTokenAuthorizationService authService = mock(UserTokenAuthorizationService.class);
        AdminMetricsClientService clientService = mock(AdminMetricsClientService.class);
        doNothing().when(authService).requireAdminUser("Bearer token");
        String reason = "Invalid product terms: effectiveFrom cannot be in the past; leave it empty to take effect now";
        byte[] body = ("{\"message\":\"" + reason + "\"}").getBytes(StandardCharsets.UTF_8);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        when(clientService.pricingCatalog(eq(HttpMethod.POST), eq("/products/7/terms-versions"), any()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", headers, body, StandardCharsets.UTF_8));
        AdminOperationsController controller = new AdminOperationsController(authService, clientService, mock(AdminReportService.class));

        ResponseEntity<JsonNode> response = controller
                .createTermsVersion("Bearer token", 7L, JsonNodeFactory.instance.objectNode())
                .block();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("message").asText()).isEqualTo(reason);
    }

    @Test
    void catalogRequestsNeedAnAdmin() {
        UserTokenAuthorizationService authService = mock(UserTokenAuthorizationService.class);
        AdminMetricsClientService clientService = mock(AdminMetricsClientService.class);
        doThrow(new IllegalArgumentException("Admin role required")).when(authService).requireAdminUser("Bearer borrower");
        AdminOperationsController controller = new AdminOperationsController(authService, clientService, mock(AdminReportService.class));

        assertThatThrownBy(() -> controller.createInvestor("Bearer borrower", JsonNodeFactory.instance.objectNode()).block())
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("403");
        verifyNoInteractions(clientService);
    }
}
