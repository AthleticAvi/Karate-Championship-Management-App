package com.management.account.web;

import com.management.account.domain.AccountRole;
import com.management.web.ApiPaths;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the caller who they are: the username the credentials belong to and its role. A client
 * checks credentials with it, because wrong ones answer 401 here as anywhere.
 *
 * <p>Read from the credentials the chain has just checked against the stored account, so it reads
 * nothing more. The role comes through the servlet API, as a game's status change finds it. The
 * chain lets in only the two roles an account can hold, so one that is not an Admin is a
 * Scorekeeper.
 */
@RestController
public class CallerController {

  @GetMapping(ApiPaths.ME)
  public AccountResponse getCaller(Principal principal, HttpServletRequest request) {
    AccountRole role =
        request.isUserInRole(AccountRole.ADMIN.name())
            ? AccountRole.ADMIN
            : AccountRole.SCOREKEEPER;
    return new AccountResponse(principal.getName(), role);
  }
}
