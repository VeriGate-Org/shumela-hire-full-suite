package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.RequisitionKpiBucket;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The four-bucket time-to-hire dashboard — register item #40.
 *
 * <p>Follows the same convention {@link RequisitionSummaryResponse} established: one object,
 * computed over the whole set, never paginated — a bucket count that only reflects a loaded page
 * would drift the moment someone turns to page two.</p>
 *
 * <p>{@code totalConsidered} and {@code unbucketed} exist so the dashboard can be honest about a
 * known gap in the register's own four-bucket spec: a requisition not yet approved, filled within
 * target, or rejected after approval fits none of the four named buckets. Rather than hide that
 * (bucket counts that silently don't sum to the total), it's surfaced as a plain number.</p>
 */
public class TimeToHireKpiSummaryResponse {

    private Map<String, Integer> countsByBucket = new LinkedHashMap<>();
    private Map<String, List<Item>> itemsByBucket = new LinkedHashMap<>();
    private int totalConsidered;
    private int unbucketed;

    public static TimeToHireKpiSummaryResponse from(
            List<Requisition> requisitions,
            java.util.function.Function<Requisition, RequisitionKpiBucket> classifier,
            java.util.function.Function<Requisition, Integer> elapsedCalculator) {

        TimeToHireKpiSummaryResponse response = new TimeToHireKpiSummaryResponse();
        for (RequisitionKpiBucket bucket : RequisitionKpiBucket.values()) {
            response.countsByBucket.put(bucket.name(), 0);
            response.itemsByBucket.put(bucket.name(), new ArrayList<>());
        }

        response.totalConsidered = requisitions.size();
        int bucketed = 0;
        for (Requisition requisition : requisitions) {
            RequisitionKpiBucket bucket = classifier.apply(requisition);
            if (bucket == null) {
                continue;
            }
            bucketed++;
            response.countsByBucket.merge(bucket.name(), 1, Integer::sum);
            Integer elapsed = bucket == RequisitionKpiBucket.NO_KPI_APPLIED
                    ? null : elapsedCalculator.apply(requisition);
            response.itemsByBucket.get(bucket.name()).add(Item.of(requisition, elapsed));
        }
        response.unbucketed = response.totalConsidered - bucketed;

        return response;
    }

    public Map<String, Integer> getCountsByBucket() { return countsByBucket; }
    public void setCountsByBucket(Map<String, Integer> countsByBucket) { this.countsByBucket = countsByBucket; }

    public Map<String, List<Item>> getItemsByBucket() { return itemsByBucket; }
    public void setItemsByBucket(Map<String, List<Item>> itemsByBucket) { this.itemsByBucket = itemsByBucket; }

    public int getTotalConsidered() { return totalConsidered; }
    public void setTotalConsidered(int totalConsidered) { this.totalConsidered = totalConsidered; }

    public int getUnbucketed() { return unbucketed; }
    public void setUnbucketed(int unbucketed) { this.unbucketed = unbucketed; }

    /** One requisition's line in a bucket — enough for the UI to list and link through. */
    public static class Item {
        private String id;
        private String jobTitle;
        private String department;
        private Integer targetWorkingDays;
        /** Working days from approval to now (still open) or to filledAt (closed). Null for NO_KPI_APPLIED. */
        private Integer workingDaysElapsed;

        static Item of(Requisition requisition, Integer elapsed) {
            Item item = new Item();
            item.id = requisition.getId();
            item.jobTitle = requisition.getJobTitle();
            item.department = requisition.getDepartment();
            item.targetWorkingDays = requisition.getTimeToHireTargetWorkingDays();
            item.workingDaysElapsed = elapsed;
            return item;
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public String getJobTitle() { return jobTitle; }
        public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }

        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }

        public Integer getTargetWorkingDays() { return targetWorkingDays; }
        public void setTargetWorkingDays(Integer targetWorkingDays) { this.targetWorkingDays = targetWorkingDays; }

        public Integer getWorkingDaysElapsed() { return workingDaysElapsed; }
        public void setWorkingDaysElapsed(Integer workingDaysElapsed) { this.workingDaysElapsed = workingDaysElapsed; }
    }
}
