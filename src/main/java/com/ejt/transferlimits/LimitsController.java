package com.ejt.transferlimits;

import com.ejt.transferlimits.LimitModels.AccountLimitsResponse;
import com.ejt.transferlimits.LimitModels.ChannelLimit;
import com.ejt.transferlimits.LimitModels.TransferRequest;
import com.ejt.transferlimits.LimitModels.TransferResponse;
import com.ejt.transferlimits.LimitModels.UpdateLimitsRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts/{accountId}")
public class LimitsController {
  private static final String ACCOUNT_PATTERN = "[A-Za-z0-9_-]{1,64}";
  private final LimitsService service;

  public LimitsController(LimitsService service) {
    this.service = service;
  }

  @GetMapping("/limits")
  public AccountLimitsResponse getLimits(
      @PathVariable @Pattern(regexp = ACCOUNT_PATTERN) String accountId) {
    return service.getLimits(accountId);
  }

  @PutMapping("/limits/{channelId}")
  public ChannelLimit updateLimits(
      @PathVariable @Pattern(regexp = ACCOUNT_PATTERN) String accountId,
      @PathVariable Channel channelId,
      @Valid @RequestBody UpdateLimitsRequest request) {
    return service.updateLimits(accountId, channelId, request);
  }

  @PostMapping("/transfer-validations")
  public TransferResponse validateTransfer(
      @PathVariable @Pattern(regexp = ACCOUNT_PATTERN) String accountId,
      @Valid @RequestBody TransferRequest request) {
    return service.validateTransfer(accountId, request);
  }
}
