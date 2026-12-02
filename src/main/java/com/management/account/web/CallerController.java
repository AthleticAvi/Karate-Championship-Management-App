package com.management.account.web;

import com.management.account.domain.AccountRole;
import com.management.web.ApiPaths;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.Arrays;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the caller who they are: the username the credentials belong to and its role. A client
 * checks credentials with it, because wrong ones answer 401 here as anywhere.
 *
 * <p>Read from the credentials the chain has just checked against the stored account, so it reads
 * nothing more. The role comes through the servlet API, found by its name, so it is the role the
 * account holds and never a guess. An account holds exactly one.
 */
@RestController
public class CallerController {

  @GetMapping(ApiPaths.ME)
  public AccountResponse getCaller(Principal principal, HttpServletRequest request) {
    AccountRole role =
        Arrays.stream(AccountRole.values())
            .filter(held -> request.isUserInRole(held.name()))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("The caller holds no account role"));
    return new AccountResponse(principal.getName(), role);
  }
}
