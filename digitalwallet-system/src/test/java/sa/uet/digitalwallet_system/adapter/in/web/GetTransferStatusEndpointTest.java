package sa.uet.digitalwallet_system.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import sa.uet.digitalwallet_system.adapter.in.security.JwtAuthenticationFilter;
import sa.uet.digitalwallet_system.adapter.in.security.SecurityConfig;
import sa.uet.digitalwallet_system.adapter.in.web.controller.TransactionController;
import sa.uet.digitalwallet_system.adapter.in.web.handler.GlobalExceptionHandler;
import sa.uet.digitalwallet_system.adapter.out.security.JwtTokenGenerator;
import sa.uet.digitalwallet_system.application.port.in.*;
import sa.uet.digitalwallet_system.domain.exception.TransferNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;
import sa.uet.digitalwallet_system.domain.model.User;
import sa.uet.digitalwallet_system.domain.model.Wallet;
import sa.uet.digitalwallet_system.adapter.in.web.ratelimit.UserRateLimiter;

import java.time.Instant;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = TransactionController.class, properties = {
        "app.jwt.secret=get-transfer-status-test-signing-key-2026", "app.jwt.expiration-ms=86400000",
        "app.ratelimit.enabled=false"
})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, UserRateLimiter.class,
        JwtTokenGenerator.class, GlobalExceptionHandler.class})
class GetTransferStatusEndpointTest {

    private static final String PATH = "/api/v1/transactions/{ref}/status";

    @Autowired WebApplicationContext context;
    @Autowired JwtTokenGenerator tokenGenerator;

    @MockitoBean GetWalletUseCase getWalletUseCase;
    @MockitoBean TopupUseCase topupUseCase;
    @MockitoBean WithdrawUseCase withdrawUseCase;
    @MockitoBean TransferUseCase transferUseCase;
    @MockitoBean GetTransactionsUseCase getTransactionsUseCase;
    @MockitoBean GetTransferStatusUseCase getTransferStatusUseCase;
    @MockitoBean SubmitTransferUseCase submitTransferUseCase;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void returns200WithTransferStatusJson() throws Exception {
        stubWallet(99L, 10L);
        Instant submitted = Instant.parse("2026-12-08T09:00:00Z");
        Instant finished = Instant.parse("2026-12-08T09:00:01Z");
        TransferStatus status = new TransferStatus("ref-123", 10L, TransferStatus.State.COMPLETED, null, submitted, finished);
        when(getTransferStatusUseCase.getStatus("ref-123", 10L)).thenReturn(status);

        mvc.perform(get(PATH, "ref-123").header("Authorization", "Bearer " + token(99L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.referenceCode").value("ref-123"))
                .andExpect(jsonPath("$.data.state").value("COMPLETED"))
                .andExpect(jsonPath("$.data.submittedAt").value("2026-12-08T09:00:00Z"))
                .andExpect(jsonPath("$.data.finishedAt").value("2026-12-08T09:00:01Z"));
    }

    @Test
    void returns404WhenTransferNotFound() throws Exception {
        stubWallet(99L, 10L);
        when(getTransferStatusUseCase.getStatus("missing-ref", 10L))
                .thenThrow(new TransferNotFoundException("Transfer not found: missing-ref"));

        mvc.perform(get(PATH, "missing-ref").header("Authorization", "Bearer " + token(99L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void returns401WhenMissingToken() throws Exception {
        mvc.perform(get(PATH, "ref-123"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(getWalletUseCase, getTransferStatusUseCase);
    }

    private String token(long userId) {
        return tokenGenerator.generateToken(User.builder().id(userId)
                .username("status-user-" + userId).role("ROLE_USER").build());
    }

    private void stubWallet(long userId, long walletId) {
        when(getWalletUseCase.getWallet(userId)).thenReturn(Wallet.builder().id(walletId)
                .userId(userId).walletNumber("WAL" + walletId).balance(0L).status("ACTIVE").build());
    }
}