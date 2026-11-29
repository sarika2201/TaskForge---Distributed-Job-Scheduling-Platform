package com.taskforge.controlplane.repository.specification;

import com.taskforge.common.model.JobPriority;
import com.taskforge.common.model.JobStatus;
import com.taskforge.common.model.JobType;
import com.taskforge.controlplane.entity.Job;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/**
 * Composable JPA Specifications for filtering and searching {@link Job} records.
 */
public final class JobSpecifications {

    private JobSpecifications() {
    }

    public static Specification<Job> withFilters(
            UUID ownerUserId,
            JobStatus status,
            JobPriority priority,
            JobType jobType,
            String search) {
        return Specification.where(ownedBy(ownerUserId))
                .and(hasStatusOrNotArchived(status))
                .and(hasPriority(priority))
                .and(hasJobType(jobType))
                .and(matchesSearch(search));
    }

    private static Specification<Job> ownedBy(UUID ownerUserId) {
        if (ownerUserId == null) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("createdBy").get("id"), ownerUserId);
    }

    private static Specification<Job> hasStatusOrNotArchived(JobStatus status) {
        if (status != null) {
            return (root, query, cb) -> cb.equal(root.get("status"), status);
        }
        return (root, query, cb) -> cb.notEqual(root.get("status"), JobStatus.ARCHIVED);
    }

    private static Specification<Job> hasPriority(JobPriority priority) {
        if (priority == null) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("priority"), priority);
    }

    private static Specification<Job> hasJobType(JobType jobType) {
        if (jobType == null) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("jobType"), jobType);
    }

    private static Specification<Job> matchesSearch(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }
        String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("name")), pattern),
                cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern));
    }
}
