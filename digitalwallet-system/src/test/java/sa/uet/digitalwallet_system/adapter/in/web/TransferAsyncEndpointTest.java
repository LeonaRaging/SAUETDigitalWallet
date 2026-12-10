package sa.uet.digitalwallet_system.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import sa.uet.digitalwallet_system.adapter.in.security.JwtAuthenticationFilter;
import sa.uet.digitalwallet_system.adapter.in.security.SecurityConfig;
import sa.uet.digitalwallet_system.adapter.in.web.controller.TransactionController;
import sa.uet.digitalwallet_system.adapter.in.web.handler.GlobalExceptionHandler;
import sa.uet.digitalwallet_system.adapter.in.web.ratelimit.UserRateLimiter;
import sa.uet.digitalwallet_system.adapter.out.security.JwtTokenGenerator;
import sa.uet.digitalwallet_system.application.port.in.*;
import sa.uet.digitalwallet_system.domain.exception.QueueUnavailableException;
import sa.uet.digitalwallet_system.domain.exception.WalletNotFoundException;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;
import sa.uet.digitalwallet_system.domain.model.User;
import sa.uet.digitalwallet_system.domain.model.Wallet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** POST /transfer with app.transfer.async=true (I5): queued, 202, no money moved in the request. */
@WebMvcTest(controllers = TransactionController.class, properties = {
        "app.jwt.secret=transfer-async-endpoint-test-signing-key-2026", "app.jwt.expiration-ms=86400000",
        "app.ratelimit.enabled=false",
        "app.transfer.async=true"
})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, UserRateLimiter.class, JwtTokenGenerator.class,
        GlobalExceptionHandler.class})
class TransferAsyncEndpointTest {
    private static final String PATH = "/api/v1/transactions/transfer";
    private static final String BODY = "{\"targetWalletNumber\":\"WAL20\",\"amount\":250,\"description\":\"Chuyen tien\"}";
    private static final String KEY = "3f6c1a2e-8b4d-4e9a-9c7b-5d2e1f0a7b31";
    @Autowired WebApplicationContext context;
    @Autowired JwtTokenGenerator tokenGenerator;
    @MockitoBean GetWalletUseCase getWalletUseCase;
    @MockitoBean TopupUseCase topupUseCase;
    @MockitoBean WithdrawUseCase withdrawUseCase;
    @MockitoBean TransferUseCase transferUseCase;
    @MockitoBean GetTransactionsUseCase getTransactionsUseCase;
    @MockitoBean SubmitTransferUseCase submitTransferUseCase;
    @MockitoBean GetTransferStatusUseCase getTransferStatusUseCase;
    MockMvc mvc;

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(getWalletUseCase.getWallet(99L)).thenReturn(
                Wallet.builder().id(10L).userId(99L).walletNumber("WAL10").balance(1000L).status("ACTIVE").build());
    }

    @Test void acceptedReturns202WithLocationAndPendingStatus_withoutCallingTransfer() throws Exception {
        when(submitTransferUseCase.submit(any())).thenReturn(TransferStatus.pending(KEY, 10L));

        request(KEY).andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/transactions/" + KEY + "/status"))
                .andExpect(jsonPath("$.status").value(202))
                .andExpect(jsonPath("$.message").value("Transfer accepted"))
                .andExpect(jsonPath("$.data.referenceCode").value(KEY))
                .andExpect(jsonPath("$.data.state").value("PENDING"))
                .andExpect(jsonPath("$.data.submittedAt").exists());

        ArgumentCaptor<TransferCommand> command = ArgumentCaptor.forClass(TransferCommand.class);
        verify(submitTransferUseCase).submit(command.capture());
        assertEquals(10L, command.getValue().getSourceWalletId());
        assertEquals("WAL20", command.getValue().getTargetWalletNumber());
        assertEquals(250L, command.getValue().getAmount());
        assertEquals(KEY, command.getValue().getIdempotencyKey());
        verifyNoInteractions(transferUseCase);
    }

    @Test void queueUnavailableReturns503() throws Exception {
        when(submitTransferUseCase.submit(any())).thenThrow(new QueueUnavailableException("Transfer queue unavailable"));

        request(KEY).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(transferUseCase);
    }

    @Test void missingTargetReturns404() throws Exception {
        when(submitTransferUseCase.submit(any())).thenThrow(new WalletNotFoundException("Target wallet not found: WAL20"));

        request(KEY).andExpect(status().isNotFound());
        verifyNoInteractions(transferUseCase);
    }

    @Test void missingTokenReturns401() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(submitTransferUseCase, transferUseCase);
    }

    private ResultActions request(String key) throws Exception {
        return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + token())
                .header("Idempotency-Key", key)
                .content(BODY));
    }

    private String token() { return tokenGenerator.generateToken(User.builder().id(99L)
            .username("transfer-user").role("ROLE_USER").build()); }
}
