package sa.uet.digitalwallet_system.adapter.in.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import sa.uet.digitalwallet_system.adapter.in.web.dto.request.TopupRequest;
import sa.uet.digitalwallet_system.adapter.in.web.dto.request.TransferRequest;
import sa.uet.digitalwallet_system.adapter.in.web.dto.request.WithdrawRequest;
import sa.uet.digitalwallet_system.adapter.in.web.dto.response.ApiResponse;
import sa.uet.digitalwallet_system.adapter.in.web.dto.response.ErrorResponse;
import sa.uet.digitalwallet_system.adapter.in.web.dto.response.TransactionResponse;
import sa.uet.digitalwallet_system.adapter.in.web.dto.response.TransferStatusResponse;
import sa.uet.digitalwallet_system.application.port.in.*;
import sa.uet.digitalwallet_system.domain.model.Transaction;
import sa.uet.digitalwallet_system.domain.model.TransferStatus;
import sa.uet.digitalwallet_system.domain.model.Wallet;

import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
@Tag(name = "Transactions", description = "Endpoints for topup, withdraw, transfer, and transaction history")
@SecurityRequirement(name = "bearerAuth")
public class TransactionController {

    private final GetWalletUseCase getWalletUseCase;
    private final TopupUseCase topupUseCase;
    private final WithdrawUseCase withdrawUseCase;
    private final TransferUseCase transferUseCase;
    private final GetTransactionsUseCase getTransactionsUseCase;
    private final GetTransferStatusUseCase getTransferStatusUseCase;
    private final SubmitTransferUseCase submitTransferUseCase;

    // true = transfer goes through the RabbitMQ queue and returns 202 (I5); false = synchronous, 200.
    // Not final: @RequiredArgsConstructor skips it and Spring injects it after construction.
    @Value("${app.transfer.async}")
    private boolean asyncTransfer;

    @PostMapping("/topup")
    @Operation(summary = "Topup wallet", description = "Transfers money from linked bank account to wallet")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Topup successful"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed / Wallet not active",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Not authenticated",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Wallet or linked bank account not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<TransactionResponse>> topup(
            @AuthenticationPrincipal Long userId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TopupRequest request) {
        Wallet wallet = getWalletUseCase.getWallet(userId);
        TopupCommand command = new TopupCommand(
                wallet.getId(),
                request.getLinkedBankAccountId(),
                request.getAmount(),
                request.getDescription(),
                idempotencyKey
        );
        Transaction tx = topupUseCase.topup(command);
        return ResponseEntity.ok(ApiResponse.success("Topup successful", TransactionResponse.fromDomain(tx)));
    }

    @PostMapping("/withdraw")
    @Operation(summary = "Withdraw money", description = "Transfers money from wallet to linked bank account")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Withdraw successful"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed / Wallet not active / Insufficient balance",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Not authenticated",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Wallet or linked bank account not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<TransactionResponse>> withdraw(
            @AuthenticationPrincipal Long userId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody WithdrawRequest request) {
        Wallet wallet = getWalletUseCase.getWallet(userId);
        WithdrawCommand command = new WithdrawCommand(
                wallet.getId(),
                request.getLinkedBankAccountId(),
                request.getAmount(),
                request.getDescription(),
                idempotencyKey
        );
        Transaction tx = withdrawUseCase.withdraw(command);
        return ResponseEntity.ok(ApiResponse.success("Withdraw successful", TransactionResponse.fromDomain(tx)));
    }

    @PostMapping("/transfer")
    @Operation(summary = "Transfer money", description = "Transfers money from caller's wallet to another wallet by wallet number. "
            + "When app.transfer.async=true the transfer is queued and 202 is returned; poll the Location URL for its status")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Transfer successful (synchronous mode)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "202", description = "Transfer accepted into the queue (async mode); "
                    + "body is the PENDING status, Location points to GET /transactions/{referenceCode}/status"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed / Wallet not active / Insufficient balance",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Not authenticated",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Source or target wallet not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Idempotency key already used but transaction doesn't match",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503", description = "Transfer queue unavailable or full (async mode)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<?>> transfer(
            @AuthenticationPrincipal Long userId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        Wallet wallet = getWalletUseCase.getWallet(userId);
        TransferCommand command = new TransferCommand(
                wallet.getId(),
                request.getTargetWalletNumber(),
                request.getAmount(),
                request.getDescription(),
                idempotencyKey
        );
        if (asyncTransfer) {
            TransferStatus status = submitTransferUseCase.submit(command);
            return ResponseEntity.accepted()
                    .location(URI.create("/api/v1/transactions/" + status.referenceCode() + "/status"))
                    .body(ApiResponse.accepted("Transfer accepted",TransferStatusResponse.fromDomain(status)));
        }
        Transaction tx = transferUseCase.transfer(command);
        return ResponseEntity.ok(ApiResponse.success("Transfer successful", TransactionResponse.fromDomain(tx)));
    }

    @GetMapping
    @Operation(
        summary = "Get transaction history",
        description = """
                Retrieves all inbound and outbound transactions for the current user's wallet.
                Supports pagination using query parameters:
                - page: Page number (default: 0)
                - size: Number of records per page (default: 20)
                """
        )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Transaction history retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Not authenticated",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Wallet not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<TransactionResponse>>> getTransactions(
            @AuthenticationPrincipal Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Wallet wallet = getWalletUseCase.getWallet(userId);
        List<TransactionResponse> history = getTransactionsUseCase.getTransactions(wallet.getId(), safePage, safeSize)
                .stream()
                .map(TransactionResponse::fromDomain)
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(history));
    }
        
    @GetMapping("/{referenceCode}/status")
    @Operation(summary = "Get transfer status", description = "Retrieves the processing status of a queued transfer")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Transfer status retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Not authenticated",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Wallet or transfer not found",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<TransferStatusResponse>> transferStatus(
            @AuthenticationPrincipal Long userId,
            @PathVariable String referenceCode) {
        Wallet wallet = getWalletUseCase.getWallet(userId);
        TransferStatus status = getTransferStatusUseCase.getStatus(referenceCode, wallet.getId());
        return ResponseEntity.ok(ApiResponse.success(TransferStatusResponse.fromDomain(status)));
    }
}

