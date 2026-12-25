package com.stackportal.service.user;

import com.stackportal.entity.tenant.User;
import com.stackportal.entity.tenant.RoleName;
import org.springframework.data.jpa.domain.Specification;

public final class UserSpecifications {

    private UserSpecifications() {
    }

    public static Specification<User> withFilters(String search, Boolean active, Boolean emailVerified, RoleName role) {
        return Specification.where(matchesSearch(search))
                .and(hasActiveStatus(active))
                .and(hasEmailVerifiedStatus(emailVerified)).and(hasRole(role));
    }

    private static Specification<User> hasRole(RoleName role) {
        return (root, query, cb) -> role == null ? cb.conjunction() : cb.equal(root.join("roles").get("roleName"), role);
    }

    private static Specification<User> matchesSearch(String search) {
        return (root, query, criteriaBuilder) -> {
            if (search == null || search.isBlank()) {
                return criteriaBuilder.conjunction();
            }

            String pattern = "%" + search.trim().toLowerCase() + "%";
            return criteriaBuilder.or(
                    criteriaBuilder.like(criteriaBuilder.lower(root.get("name")), pattern),
                    criteriaBuilder.like(criteriaBuilder.lower(root.get("username")), pattern),
                    criteriaBuilder.like(criteriaBuilder.lower(root.get("email")), pattern)
            );
        };
    }

    private static Specification<User> hasActiveStatus(Boolean active) {
        return (root, query, criteriaBuilder) -> active == null
                ? criteriaBuilder.conjunction()
                : criteriaBuilder.equal(root.get("active"), active);
    }

    private static Specification<User> hasEmailVerifiedStatus(Boolean emailVerified) {
        return (root, query, criteriaBuilder) -> emailVerified == null
                ? criteriaBuilder.conjunction()
                : criteriaBuilder.equal(root.get("emailVerified"), emailVerified);
    }
}
