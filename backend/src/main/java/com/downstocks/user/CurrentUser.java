package com.downstocks.user;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * The logged-in user for the current web request, set by the auth filter. Controllers use this so a
 * user id is never taken from the request body or URL.
 */
public final class CurrentUser {
  public static final String ATTR_ID = "ds.userId";
  public static final String ATTR_ROLE = "ds.role";

  private CurrentUser() {}

  public static long id() {
    Object v = attrs().getAttribute(ATTR_ID, RequestAttributes.SCOPE_REQUEST);
    if (v == null) throw new IllegalStateException("Not logged in");
    return (Long) v;
  }

  /** The logged-in user's id, or null for a visitor browsing the public market pages. */
  public static Long idOrNull() {
    return (Long) attrs().getAttribute(ATTR_ID, RequestAttributes.SCOPE_REQUEST);
  }

  public static boolean isAdmin() {
    return User.Role.ADMIN.equals(attrs().getAttribute(ATTR_ROLE, RequestAttributes.SCOPE_REQUEST));
  }

  private static RequestAttributes attrs() {
    RequestAttributes a = RequestContextHolder.getRequestAttributes();
    if (a == null) throw new IllegalStateException("No web request");
    return a;
  }
}
