package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.JobAd;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.JobAdDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Optional;

/**
 * What a candidate needs to recognise the job an application is for.
 *
 * <p>An application stores only the id it was filed against — a job posting id, or an advert id
 * when the advert had no posting — and, depending on which form filed it, possibly no title at
 * all. The signed-in apply page posted only the id, so "My Applications" listed cards with no job
 * on them and a details panel of blank fields. This looks the job up from whichever record the id
 * names: the posting carries the fullest description, the advert fills what the posting lacks.</p>
 */
@Service
public class ApplicationJobDetailsResolver {

    private static final Logger logger = LoggerFactory.getLogger(ApplicationJobDetailsResolver.class);

    private final JobPostingDataRepository jobPostingRepository;
    private final JobAdDataRepository jobAdRepository;

    public ApplicationJobDetailsResolver(JobPostingDataRepository jobPostingRepository,
                                         JobAdDataRepository jobAdRepository) {
        this.jobPostingRepository = jobPostingRepository;
        this.jobAdRepository = jobAdRepository;
    }

    public record JobDetails(String title, String department, String location, String employmentType,
                             String description, String requirements, String benefits, LocalDate closingDate) {
        static JobDetails empty() {
            return new JobDetails(null, null, null, null, null, null, null, null);
        }
    }

    public JobDetails resolve(String jobId) {
        if (jobId == null || jobId.isBlank()) return JobDetails.empty();
        try {
            Optional<JobPosting> posting = jobPostingRepository.findById(jobId);
            Optional<JobAd> ad = jobAdRepository.findByJobPostingId(jobId).or(() -> jobAdRepository.findById(jobId));
            if (posting.isEmpty() && ad.isPresent() && ad.get().getJobPostingId() != null) {
                posting = jobPostingRepository.findById(ad.get().getJobPostingId());
            }
            JobPosting p = posting.orElse(null);
            JobAd a = ad.orElse(null);
            return new JobDetails(
                    first(p == null ? null : p.getTitle(), a == null ? null : a.getTitle()),
                    first(p == null ? null : p.getDepartment(), a == null ? null : a.getDepartment()),
                    first(p == null ? null : p.getLocation(), a == null ? null : a.getLocation()),
                    first(p == null || p.getEmploymentType() == null ? null : p.getEmploymentType().name(),
                            a == null ? null : a.getEmploymentType()),
                    first(p == null ? null : p.getDescription(), a == null ? null : plainText(a.getHtmlBody())),
                    p == null ? null : p.getRequirements(),
                    p == null ? null : p.getBenefits(),
                    a != null && a.getClosingDate() != null ? a.getClosingDate()
                            : p != null && p.getApplicationDeadline() != null ? p.getApplicationDeadline().toLocalDate() : null);
        } catch (RuntimeException e) {
            // Context for a candidate's own list; a lookup failure must not take the list down.
            logger.warn("Could not resolve job details for {}: {}", jobId, e.getMessage());
            return JobDetails.empty();
        }
    }

    private static String first(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        return b != null && !b.isBlank() ? b : null;
    }

    static String plainText(String html) {
        if (html == null || html.isBlank()) return null;
        String text = html.replaceAll("(?i)<br\\s*/?>|</p>|</li>|</h[1-6]>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n\\s*\\n+", "\n\n")
                .trim();
        return text.isEmpty() ? null : text;
    }
}
