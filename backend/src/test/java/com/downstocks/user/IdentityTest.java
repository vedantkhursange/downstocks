package com.downstocks.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class IdentityTest {
  @Test
  void emailsAreLowerCasedAndLoseATrailingDot() {
    assertEquals("name@gmail.com", Identity.parse(" Name@Gmail.com. ").value());
    assertEquals(Identity.Type.EMAIL, Identity.parse("name@gmail.com").type());
  }

  @Test
  void indianMobilesAreNormalised() {
    assertEquals("+919876543210", Identity.parse("098765-43210").value());
    assertEquals("+919876543210", Identity.parse("+91 98765 43210").value());
  }

  @Test
  void nonsenseIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> Identity.parse("name@gmail"));
    assertThrows(IllegalArgumentException.class, () -> Identity.parse("12345"));
  }
}
