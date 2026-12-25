package com.stackportal.repository.tenant;

import com.stackportal.entity.tenant.Role;
import com.stackportal.entity.tenant.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {
    Optional<Role> findByRoleName(RoleName roleName);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Role r where r.roleName = :name")
    Optional<Role> lockByRoleName(@Param("name") RoleName roleName);
}

