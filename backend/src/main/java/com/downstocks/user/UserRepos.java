package com.downstocks.user;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repositories for users and their logins. */
public final class UserRepos {
  private UserRepos() {}

  public interface Users extends JpaRepository<User, Long> {
    long countByCreatedAtAfter(Instant t);

    long countByLastLoginAtAfter(Instant t);

    List<User> findTop200ByOrderByIdDesc();
  }

  public interface Identities extends JpaRepository<Identity, Long> {
    Optional<Identity> findByTypeAndValue(Identity.Type type, String value);

    List<Identity> findByUserId(Long userId);

    List<Identity> findByUserIdIn(List<Long> userIds);
  }
}
