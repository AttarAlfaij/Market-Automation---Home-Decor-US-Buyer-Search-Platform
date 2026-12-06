package com.exportautomation.service;

import com.exportautomation.dto.BulkCampaignResponse;
import com.exportautomation.dto.CampaignRecipient;
import com.exportautomation.dto.RecipientResult;
import com.exportautomation.dto.SendCampaignRequest;
import com.exportautomation.dto.TestEmailRequest;
import com.exportautomation.entity.Buyer;
import com.exportautomation.entity.Campaign;
import com.exportautomation.entity.CampaignRecipientExclusion;
import com.exportautomation.entity.EmailLog;
import com.exportautomation.exception.ResourceNotFoundException;
import com.exportautomation.repository.BuyerRepository;
import com.exportautomation.repository.CampaignRecipientExclusionRepository;
import com.exportautomation.repository.CampaignRepository;
import com.exportautomation.repository.EmailLogRepository;
import com.exportautomation.security.CurrentUserService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Service
public class EmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmailService.class);

    @Autowired
    private BuyerRepository buyerRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EmailLogRepository emailLogRepository;

    @Autowired
    private CampaignRecipientExclusionRepository exclusionRepository;

    @Autowired
    private com.exportautomation.repository.CampaignResponseRepository responseRepository;

    @Autowired
    private CurrentUserService currentUserService;

    @Autowired
    private UserMailSenderFactory userMailSenderFactory;

    @Value("${campaign.upload.dir:uploads/campaign-attachments}")
    private String uploadDir;

    private final ConcurrentHashMap<Long, Boolean> activeCampaigns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, SendJob> sendJobs = new ConcurrentHashMap<>();

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    public Map<String, Object> sendTestEmail(TestEmailRequest request) {
        Long userId = currentUserService.getCurrentUserId();
        Campaign campaign = getOwnedCampaign(request.getCampaignId(), userId);

        CurrentUserService.SmtpCredentials creds = currentUserService.getDecryptedSmtpCredentials(userId);
        JavaMailSender userMailSender = userMailSenderFactory.createGmailSender(
                creds.sendingEmail(), creds.gmailAppPassword());
        String fromAddress = creds.sendingEmail();

        String subject = personalizeText(campaign.getEmailSubject(), request.getBuyerName(), request.getCompanyName());
        String body = personalizeText(campaign.getEmailBody(), request.getBuyerName(), request.getCompanyName());

        EmailLog emailLog = new EmailLog();
        emailLog.setUserId(userId);
        emailLog.setCampaignId(campaign.getId());
        emailLog.setEmail(request.getRecipientEmail());
        emailLog.setSubject(subject);

        try {
            MimeMessage message = userMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setFrom(fromAddress);
            helper.setTo(request.getRecipientEmail());
            helper.setSubject(subject);
            helper.setText(ensureHtmlBody(body), true);

            if (campaign.getAttachmentPath() != null && !campaign.getAttachmentPath().isEmpty()) {
                Path attachmentPath = Paths.get(campaign.getAttachmentPath());
                if (Files.exists(attachmentPath)) {
                    FileSystemResource resource = new FileSystemResource(attachmentPath.toFile());
                    String attachmentName = campaign.getAttachmentName() != null
                            ? campaign.getAttachmentName()
                            : attachmentPath.getFileName().toString();
                    helper.addAttachment(attachmentName, resource);
                } else {
                    logger.warn("Attachment file not found at: {}", campaign.getAttachmentPath());
                }
            }

            userMailSender.send(message);

            emailLog.setStatus("SENT");
            emailLog.setSentAt(LocalDateTime.now());
            emailLogRepository.save(emailLog);

            Map<String, Object> result = new HashMap<>();
            result.put("recipientEmail", request.getRecipientEmail());
            result.put("campaignId", campaign.getId());
            result.put("campaignName", campaign.getCampaignName());
            result.put("subject", subject);
            result.put("attachmentIncluded", campaign.getAttachmentPath() != null
                    && Files.exists(Paths.get(campaign.getAttachmentPath())));
            return result;

        } catch (MessagingException e) {
            String rootCause = getRootCauseMessage(e);
            logger.error("Failed to send test email to {} — SMTP root cause: {}", request.getRecipientEmail(), rootCause);
            emailLog.setStatus("FAILED");
            emailLog.setSentAt(LocalDateTime.now());
            emailLog.setErrorMessage("SMTP error: " + rootCause);
            emailLogRepository.save(emailLog);
            throw new RuntimeException("Failed to send email (SMTP error): " + rootCause, e);
        } catch (Exception e) {
            String rootCause = getRootCauseMessage(e);
            logger.error("Unexpected error sending test email to {} — root cause: {}", request.getRecipientEmail(), rootCause);
            emailLog.setStatus("FAILED");
            emailLog.setSentAt(LocalDateTime.now());
            emailLog.setErrorMessage("Error: " + rootCause);
            emailLogRepository.save(emailLog);
            throw new RuntimeException("Failed to send email: " + rootCause, e);
        }
    }

    public Map<String, Object> sendSingleBuyerEmail(Long buyerId, Long campaignId) {
        Long userId = currentUserService.getCurrentUserId();
        Buyer buyer = getOwnedBuyer(buyerId, userId);
        Campaign campaign = getOwnedCampaign(campaignId, userId);

        if (buyer.getEmail() == null || buyer.getEmail().isBlank()) {
            throw new IllegalArgumentException("Buyer id=" + buyerId + " does not have a valid email address.");
        }

        if (emailLogRepository.existsByBuyerIdAndCampaignIdAndStatusAndUserId(buyerId, campaignId, "SENT", userId)) {
            throw new IllegalArgumentException("Buyer id=" + buyerId + " has already been sent campaign " + campaignId + ". Duplicate prevention: skipping.");
        }

        CurrentUserService.SmtpCredentials creds = currentUserService.getDecryptedSmtpCredentials(userId);
        JavaMailSender userMailSender = userMailSenderFactory.createGmailSender(
                creds.sendingEmail(), creds.gmailAppPassword());
        String fromAddress = creds.sendingEmail();

        String productName = buyer.getProductName() != null ? buyer.getProductName()
                : (campaign.getProductName() != null ? campaign.getProductName() : "");

        String subject = personalizeText(campaign.getEmailSubject(), buyer.getBuyerName(), buyer.getCompanyName(), productName);
        String body = personalizeText(campaign.getEmailBody(), buyer.getBuyerName(), buyer.getCompanyName(), productName);

        EmailLog emailLog = new EmailLog();
        emailLog.setUserId(userId);
        emailLog.setBuyerId(buyer.getId());
        emailLog.setCampaignId(campaign.getId());
        emailLog.setEmail(buyer.getEmail());
        emailLog.setSubject(subject);

        try {
            MimeMessage message = userMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setFrom(fromAddress);
            helper.setTo(buyer.getEmail());
            helper.setSubject(subject);
            helper.setText(ensureHtmlBody(body), true);

            if (campaign.getAttachmentPath() != null && !campaign.getAttachmentPath().isEmpty()) {
                Path attachmentPath = Paths.get(campaign.getAttachmentPath());
                if (Files.exists(attachmentPath)) {
                    FileSystemResource resource = new FileSystemResource(attachmentPath.toFile());
                    String attachmentName = campaign.getAttachmentName() != null
                            ? campaign.getAttachmentName()
                            : attachmentPath.getFileName().toString();
                    helper.addAttachment(attachmentName, resource);
                } else {
                    logger.warn("Attachment file not found at: {}", campaign.getAttachmentPath());
                }
            }

            userMailSender.send(message);

            emailLog.setStatus("SENT");
            emailLog.setSentAt(LocalDateTime.now());
            emailLog.setMessageId(readMessageId(message));
            emailLogRepository.save(emailLog);

            buyer.setEmailStatus("CONTACTED");
            buyer.setContactedAt(LocalDateTime.now());
            buyerRepository.save(buyer);

            Map<String, Object> result = new HashMap<>();
            result.put("buyerId", buyer.getId());
            result.put("buyerName", buyer.getBuyerName());
            result.put("buyerEmail", buyer.getEmail());
            result.put("campaignId", campaign.getId());
            result.put("campaignName", campaign.getCampaignName());
            result.put("subject", subject);
            result.put("attachmentIncluded", campaign.getAttachmentPath() != null
                    && Files.exists(Paths.get(campaign.getAttachmentPath())));
            return result;

        } catch (MessagingException e) {
            String rootCause = getRootCauseMessage(e);
            logger.error("Failed to send email to {} — SMTP root cause: {}", buyer.getEmail(), rootCause);
            emailLog.setStatus("FAILED");
            emailLog.setSentAt(LocalDateTime.now());
            emailLog.setErrorMessage("SMTP error: " + rootCause);
            emailLogRepository.save(emailLog);
            throw new RuntimeException("Failed to send email (SMTP error): " + rootCause, e);
        } catch (Exception e) {
            String rootCause = getRootCauseMessage(e);
            logger.error("Unexpected error sending email to {} — root cause: {}", buyer.getEmail(), rootCause);
            emailLog.setStatus("FAILED");
            emailLog.setSentAt(LocalDateTime.now());
            emailLog.setErrorMessage("Error: " + rootCause);
            emailLogRepository.save(emailLog);
            throw new RuntimeException("Failed to send email: " + rootCause, e);
        }
    }

    private String ensureHtmlBody(String body) {
        if (body == null || body.isBlank()) return body;
        if (body.contains("<") && body.contains(">")) return body;
        return "<p style=\"margin:0 0 12px 0;\">"
                + body.replace("\r\n", "\n").replace("\n", "<br />")
                + "</p>";
    }

    private String getRootCauseMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }

    private String personalizeText(String template, String buyerName, String companyName) {
        if (template == null) return "";
        return template
                .replace("{{buyerName}}", buyerName != null ? buyerName : "")
                .replace("{{companyName}}", companyName != null ? companyName : "");    }

    private String personalizeText(String template, String buyerName, String companyName, String productName) {
        if (template == null) return "";
        return template
                .replace("{{buyerName}}", buyerName != null ? buyerName : "")
                .replace("{{companyName}}", companyName != null ? companyName : "")
                .replace("{{productName}}", productName != null ? productName : "");
    }

    private String personalizeTextFull(String template, String buyerName, String companyName, String productName, String country) {
        if (template == null) return "";
        return template
                .replace("{{buyerName}}", buyerName != null ? buyerName : "")
                .replace("{{companyName}}", companyName != null ? companyName : "")
                .replace("{{productName}}", productName != null ? productName : "")
                .replace("{{country}}", country != null ? country : "");
    }

    public BulkCampaignResponse sendCampaignToEligibleBuyers(Long campaignId) {
        logger.info("====================================================================");
        logger.info("[Campaign {}] BULK SEND REQUESTED", campaignId);

        Boolean alreadyActive = activeCampaigns.putIfAbsent(campaignId, Boolean.TRUE);
        if (alreadyActive != null) {
            logger.warn("[Campaign {}] REJECTED - campaign is already being processed by another request", campaignId);
            BulkCampaignResponse rejection = new BulkCampaignResponse();
            rejection.setCampaignId(campaignId);
            rejection.setCampaignName("N/A");
            rejection.setDetails(List.of("REJECTED: Campaign " + campaignId + " is already being processed. Please wait for the current execution to finish."));
            return rejection;
        }

        try {
            Long userId = currentUserService.getCurrentUserId();
            Campaign campaign = getOwnedCampaign(campaignId, userId);

            CurrentUserService.SmtpCredentials creds = currentUserService.getDecryptedSmtpCredentials(userId);
            JavaMailSender userMailSender = userMailSenderFactory.createGmailSender(
                    creds.sendingEmail(), creds.gmailAppPassword());
            String fromAddress = creds.sendingEmail();

            BulkCampaignResponse summary = new BulkCampaignResponse();
            summary.setCampaignId(campaign.getId());
            summary.setCampaignName(campaign.getCampaignName());

            int sendingLimit = (campaign.getSendingLimit() != null && campaign.getSendingLimit() > 0)
                    ? campaign.getSendingLimit() : Integer.MAX_VALUE;
            logger.info("[Campaign {}] Campaign name: {}", campaignId, campaign.getCampaignName());
            logger.info("[Campaign {}] Hard sending limit: {}", campaignId, sendingLimit == Integer.MAX_VALUE ? "UNLIMITED" : sendingLimit);
            logger.info("[Campaign {}] Delay between emails: {}s", campaignId,
                    (campaign.getDelayBetweenEmails() != null && campaign.getDelayBetweenEmails() > 0) ? campaign.getDelayBetweenEmails() : 5);

            List<Buyer> allBuyers = buyerRepository.findByUserId(userId);
            logger.info("[Campaign {}] Total buyers for userId={}: {}", campaignId, userId, allBuyers.size());

            List<Buyer> eligibleBuyers = new ArrayList<>();
            for (Buyer b : allBuyers) {
                if (b.getEmail() == null || b.getEmail().isBlank()) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    String detail = "SKIPPED buyerId=" + b.getId() + " " + b.getBuyerName() + " - no valid email";
                    summary.getDetails().add(detail);
                    logger.info("[Campaign {}] {} reason=NO_EMAIL", campaignId, detail);
                    continue;
                }
                if (emailLogRepository.existsByBuyerIdAndCampaignIdAndStatusAndUserId(b.getId(), campaignId, "SENT", userId)) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    String detail = "SKIPPED buyerId=" + b.getId() + " " + b.getEmail() + " - already SENT for campaign " + campaignId;
                    summary.getDetails().add(detail);
                    logger.info("[Campaign {}] {} reason=ALREADY_SENT", campaignId, detail);
                    continue;
                }
                eligibleBuyers.add(b);
            }

            logger.info("[Campaign {}] Eligible buyers after duplicate/no-email filtering: {}", campaignId, eligibleBuyers.size());

            if (eligibleBuyers.size() > sendingLimit) {
                eligibleBuyers = new ArrayList<>(eligibleBuyers.subList(0, sendingLimit));
                logger.info("[Campaign {}] Trimmed to {} buyers (HARD sending limit applied)", campaignId, sendingLimit);
            } else {
                logger.info("[Campaign {}] All {} eligible buyers within sending limit", campaignId, eligibleBuyers.size());
            }

            summary.setTotalEligible(eligibleBuyers.size());

            int delaySeconds = (campaign.getDelayBetweenEmails() != null && campaign.getDelayBetweenEmails() > 0)
                    ? campaign.getDelayBetweenEmails() : 5;

            for (int i = 0; i < eligibleBuyers.size(); i++) {
                Buyer buyer = eligibleBuyers.get(i);
                int attemptNumber = i + 1;

                if (emailLogRepository.existsByBuyerIdAndCampaignIdAndStatusAndUserId(buyer.getId(), campaignId, "SENT", userId)) {
                    summary.setTotalAttempted(summary.getTotalAttempted() - 1);
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    String detail = "SKIPPED buyerId=" + buyer.getId() + " " + buyer.getEmail() + " - already SENT (re-check before send)";
                    summary.getDetails().add(detail);
                    logger.info("[Campaign {}] {} attempt={}/{} reason=ALREADY_SENT_RECHECK", campaignId, detail, attemptNumber, eligibleBuyers.size());
                    continue;
                }

                summary.setTotalAttempted(summary.getTotalAttempted() + 1);

                String productName = buyer.getProductName() != null ? buyer.getProductName()
                        : (campaign.getProductName() != null ? campaign.getProductName() : "");

                String subject = personalizeTextFull(campaign.getEmailSubject(), buyer.getBuyerName(), buyer.getCompanyName(), productName, buyer.getCountry());
                String body = personalizeTextFull(campaign.getEmailBody(), buyer.getBuyerName(), buyer.getCompanyName(), productName, buyer.getCountry());

                logger.info("[Campaign {}] ATTEMPT {}/{} buyerId={} email=\"{}\" subject=\"{}\" - SENDING",
                        campaignId, attemptNumber, eligibleBuyers.size(), buyer.getId(), buyer.getEmail(), subject);

                EmailLog emailLog = new EmailLog();
                emailLog.setUserId(userId);
                emailLog.setBuyerId(buyer.getId());
                emailLog.setCampaignId(campaign.getId());
                emailLog.setEmail(buyer.getEmail());
                emailLog.setSubject(subject);

                try {
                    MimeMessage message = userMailSender.createMimeMessage();
                    MimeMessageHelper helper = new MimeMessageHelper(message, true);
                    helper.setFrom(fromAddress);
                    helper.setTo(buyer.getEmail());
                    helper.setSubject(subject);
                    helper.setText(ensureHtmlBody(body), true);

                    if (campaign.getAttachmentPath() != null && !campaign.getAttachmentPath().isEmpty()) {
                        Path attachmentPath = Paths.get(campaign.getAttachmentPath());
                        if (Files.exists(attachmentPath)) {
                            FileSystemResource resource = new FileSystemResource(attachmentPath.toFile());
                            String attachmentName = campaign.getAttachmentName() != null
                                    ? campaign.getAttachmentName()
                                    : attachmentPath.getFileName().toString();
                            helper.addAttachment(attachmentName, resource);
                        } else {
                            logger.warn("[Campaign {}] Attachment file not found at: {}", campaignId, campaign.getAttachmentPath());
                        }
                    }

                    userMailSender.send(message);

                    emailLog.setStatus("SENT");
                    emailLog.setSentAt(LocalDateTime.now());
                    emailLog.setMessageId(readMessageId(message));
                    emailLogRepository.save(emailLog);

                    buyer.setEmailStatus("CONTACTED");
                    buyer.setContactedAt(LocalDateTime.now());
                    buyerRepository.save(buyer);

                    summary.setTotalSent(summary.getTotalSent() + 1);
                    String detail = "SENT buyerId=" + buyer.getId() + " " + buyer.getEmail() + " subject=\"" + subject + "\"";
                    summary.getDetails().add(detail);
                    logger.info("[Campaign {}] {} attempt={}/{} status=SENT sentAt={}", campaignId, detail, attemptNumber, eligibleBuyers.size(), LocalDateTime.now());

                } catch (Exception e) {
                    String rootCause = getRootCauseMessage(e);
                    logger.error("[Campaign {}] FAILED buyerId={} email=\"{}\" attempt={}/{} SMTP root cause: \"{}\"",
                            campaignId, buyer.getId(), buyer.getEmail(), attemptNumber, eligibleBuyers.size(), rootCause, e);
                    emailLog.setStatus("FAILED");
                    emailLog.setSentAt(LocalDateTime.now());
                    emailLog.setErrorMessage("SMTP error: " + rootCause);
                    emailLogRepository.save(emailLog);

                    summary.setTotalFailed(summary.getTotalFailed() + 1);
                    String detail = "FAILED buyerId=" + buyer.getId() + " " + buyer.getEmail() + " error=" + rootCause;
                    summary.getDetails().add(detail);
                }

                if (i < eligibleBuyers.size() - 1) {
                    try {
                        Thread.sleep(delaySeconds * 1000L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        logger.warn("[Campaign {}] INTERRUPTED after buyerId={} attempt={}", campaignId, buyer.getId(), attemptNumber);
                        summary.getDetails().add("INTERRUPTED after buyerId=" + buyer.getId() + " attempt=" + attemptNumber);
                        break;
                    }
                }
            }

            logger.info("====================================================================");
            logger.info("[Campaign {}] BULK SEND COMPLETE: eligible={} attempted={} sent={} failed={} skipped={}",
                    campaignId, summary.getTotalEligible(), summary.getTotalAttempted(),
                    summary.getTotalSent(), summary.getTotalFailed(), summary.getTotalSkipped());
            logger.info("====================================================================");

            return summary;

        } finally {
            activeCampaigns.remove(campaignId);
            logger.info("[Campaign {}] Campaign lock released", campaignId);
        }
    }

    // ── Frontend-driven review & send flow ──────────────────────────────────────

    public List<CampaignRecipient> getCampaignRecipients(Long campaignId) {
        Long userId = currentUserService.getCurrentUserId();
        Campaign campaign = getOwnedCampaign(campaignId, userId);

        List<CampaignRecipient> recipients = new ArrayList<>();
        Set<Long> excludedBuyerIds = new HashSet<>(exclusionRepository.findBuyerIdsByCampaignIdAndUserId(campaign.getId(), userId));
        for (Buyer b : buyerRepository.findByUserId(userId)) {
            if (excludedBuyerIds.contains(b.getId())) {
                continue;
            }
            CampaignRecipient r = new CampaignRecipient();
            r.setBuyerId(b.getId());
            r.setBuyerName(b.getBuyerName());
            r.setCompanyName(b.getCompanyName());
            r.setEmail(b.getEmail());
            r.setCountry(b.getCountry());
            r.setWebsite(b.getWebsite());
            r.setSourceUrl(b.getSourceUrl());
            r.setSourcePlatform(b.getSourcePlatform());
            r.setEmailStatus(b.getEmailStatus());
            // A buyer emailed through ANY campaign is shown as SENT in every
            // campaign, so a status reflects the mail's true state globally
            // instead of only inside the campaign that sent it.
            r.setAlreadySent(b.getEmail() != null && !b.getEmail().isBlank()
                    && emailLogRepository.existsByBuyerIdAndStatusAndUserId(b.getId(), "SENT", userId));
            recipients.add(r);
        }
        logger.info("[Campaign {}] Retrieved {} recipients for review", campaignId, recipients.size());
        return recipients;
    }

    public CampaignRecipient updateRecipientEmail(Long campaignId, Long buyerId, String email) {
        Long userId = currentUserService.getCurrentUserId();
        getOwnedCampaign(campaignId, userId);
        Buyer buyer = getOwnedBuyer(buyerId, userId);

        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Email is required");
        }
        String normalized = email.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid email format: " + normalized);
        }
        if (buyerRepository.existsByEmailIgnoreCaseAndIdNotAndUserId(normalized, buyerId, userId)) {
            throw new IllegalArgumentException("Another buyer already uses this email: " + normalized);
        }

        buyer.setEmail(normalized);
        buyerRepository.save(buyer);
        logger.info("[Campaign {}] Recipient buyerId={} email updated to {}", campaignId, buyerId, normalized);

        CampaignRecipient r = new CampaignRecipient();
        r.setBuyerId(buyer.getId());
        r.setBuyerName(buyer.getBuyerName());
        r.setCompanyName(buyer.getCompanyName());
        r.setEmail(buyer.getEmail());
        r.setCountry(buyer.getCountry());
        r.setWebsite(buyer.getWebsite());
        r.setSourceUrl(buyer.getSourceUrl());
        r.setSourcePlatform(buyer.getSourcePlatform());
        r.setEmailStatus(buyer.getEmailStatus());
        r.setAlreadySent(emailLogRepository.existsByBuyerIdAndCampaignIdAndStatusAndUserId(buyerId, campaignId, "SENT", userId));
        return r;
    }

    // Permanently removes a buyer from THIS campaign's recipient list only.
    // The buyer row and its relationships with other campaigns are untouched.
    public void removeRecipientFromCampaign(Long campaignId, Long buyerId) {
        Long userId = currentUserService.getCurrentUserId();
        getOwnedCampaign(campaignId, userId);
        getOwnedBuyer(buyerId, userId);

        if (!exclusionRepository.existsByCampaignIdAndBuyerIdAndUserId(campaignId, buyerId, userId)) {
            exclusionRepository.save(new CampaignRecipientExclusion(userId, campaignId, buyerId));
        }
        logger.info("[Campaign {}] Buyer id={} permanently removed from this campaign's recipient list",
                campaignId, buyerId);
    }

    // Permanently removes the given buyers from THIS campaign's recipient list only.
    // The buyer rows, their email logs and their relationships with other campaigns
    // are untouched - each selected buyer is turned into a campaign exclusion.
    public Map<String, Object> removeRecipientsFromCampaign(Long campaignId, List<Long> buyerIds) {
        if (buyerIds == null || buyerIds.isEmpty()) {
            throw new IllegalArgumentException("No buyers selected for deletion");
        }

        Set<Long> uniqueBuyerIds = new LinkedHashSet<>();
        for (Long buyerId : buyerIds) {
            if (buyerId == null) {
                throw new IllegalArgumentException("buyerIds must not contain null values");
            }
            uniqueBuyerIds.add(buyerId);
        }

        Long userId = currentUserService.getCurrentUserId();
        getOwnedCampaign(campaignId, userId);

        for (Long buyerId : uniqueBuyerIds) {
            getOwnedBuyer(buyerId, userId);
        }

        Set<Long> alreadyExcluded = new HashSet<>(
                exclusionRepository.findBuyerIdsByCampaignIdAndUserIdAndBuyerIdIn(campaignId, userId, uniqueBuyerIds));
        List<CampaignRecipientExclusion> newExclusions = new ArrayList<>();
        for (Long buyerId : uniqueBuyerIds) {
            if (!alreadyExcluded.contains(buyerId)) {
                newExclusions.add(new CampaignRecipientExclusion(userId, campaignId, buyerId));
            }
        }
        if (!newExclusions.isEmpty()) {
            exclusionRepository.saveAll(newExclusions);
        }

        logger.info("[Campaign {}] BULK DELETE: {}/{} selected buyer(s) permanently removed from this campaign's recipient list",
                campaignId, uniqueBuyerIds.size(), buyerIds.size());

        Map<String, Object> result = new HashMap<>();
        result.put("campaignId", campaignId);
        result.put("deleted", uniqueBuyerIds.size());
        result.put("buyerIds", new ArrayList<>(uniqueBuyerIds));
        return result;
    }

    public BulkCampaignResponse startCampaignSend(Long campaignId, SendCampaignRequest request) {
        logger.info("====================================================================");
        logger.info("[Campaign {}] FRONTEND SEND REQUESTED with {} recipient(s)", campaignId,
                request == null || request.getRecipients() == null ? 0 : request.getRecipients().size());

        if (request == null || request.getRecipients() == null || request.getRecipients().isEmpty()) {
            throw new IllegalArgumentException("No recipients provided. Add at least one recipient before sending.");
        }

        Long userId = currentUserService.getCurrentUserId();
        Campaign campaign = getOwnedCampaign(campaignId, userId);
        CurrentUserService.SmtpCredentials creds = currentUserService.getDecryptedSmtpCredentials(userId);
        // Validate credentials before spawning async thread
        userMailSenderFactory.createGmailSender(creds.sendingEmail(), creds.gmailAppPassword());

        Boolean alreadyActive = activeCampaigns.putIfAbsent(campaignId, Boolean.TRUE);
        if (alreadyActive != null) {
            throw new IllegalArgumentException("Campaign " + campaignId
                    + " is already being processed. Please wait for the current execution to finish.");
        }

        SendJob job = new SendJob(campaignId);
        job.total = request.getRecipients().size();
        sendJobs.put(campaignId, job);

        Thread worker = new Thread(() -> executeCampaignSend(campaign.getId(), userId, creds, request, job));
        worker.setName("campaign-send-" + campaignId);
        worker.setDaemon(true);
        worker.start();

        BulkCampaignResponse ack = new BulkCampaignResponse();
        ack.setCampaignId(campaign.getId());
        ack.setCampaignName(campaign.getCampaignName());
        ack.getDetails().add("Send started in background for " + request.getRecipients().size() + " recipient(s).");
        return ack;
    }

    public Map<String, Object> getSendJobStatus(Long campaignId) {
        Long userId = currentUserService.getCurrentUserId();
        getOwnedCampaign(campaignId, userId);
        SendJob job = sendJobs.get(campaignId);
        Map<String, Object> status = new HashMap<>();
        if (job == null) {
            status.put("running", false);
            status.put("total", 0);
            status.put("processed", 0);
            status.put("sent", 0);
            status.put("failed", 0);
            status.put("skipped", 0);
            return status;
        }
        status.put("running", job.running);
        status.put("total", job.total);
        status.put("processed", job.processed);
        status.put("sent", job.sent);
        status.put("failed", job.failed);
        status.put("skipped", job.skipped);
        if (job.error != null) status.put("error", job.error);
        if (!job.running && job.result != null) status.put("result", job.result);
        return status;
    }

    public Map<String, Object> getTrackingStats() {
        return getTrackingStats(null, null);
    }

    /**
     * Email tracking stats, optionally bounded by a date range on the actual
     * email send timestamp (email_logs.sent_at). When no dates are given the
     * response falls back to all-time counts, preserving the original keys
     * ("sent", "pending", "responses") for existing consumers.
     */
    public Map<String, Object> getTrackingStats(LocalDate startDate, LocalDate endDate) {
        if ((startDate == null) != (endDate == null)) {
            throw new IllegalArgumentException("Both startDate and endDate are required for date filtering.");
        }

        Long userId = currentUserService.getCurrentUserId();
        long successful;
        long failed;
        if (startDate != null) {
            if (startDate.isAfter(endDate)) {
                throw new IllegalArgumentException("Start date must be on or before end date.");
            }
            LocalDateTime rangeStart = startDate.atStartOfDay();
            LocalDateTime rangeEnd = endDate.plusDays(1).atStartOfDay();
            successful = emailLogRepository.countSentAtBetweenAndStatusAndUserId(userId, rangeStart, rangeEnd, "SENT");
            failed = emailLogRepository.countSentAtBetweenAndStatusAndUserId(userId, rangeStart, rangeEnd, "FAILED");
        } else {
            successful = emailLogRepository.countByUserIdAndStatus(userId, "SENT");
            failed = emailLogRepository.countByUserIdAndStatus(userId, "FAILED");
        }

        long pending = buyerRepository.countPendingContactableByUserId(userId);

        Map<String, Object> stats = new HashMap<>();
        stats.put("total", successful + failed);
        stats.put("successful", successful);
        stats.put("failed", failed);
        stats.put("pending", pending);
        if (startDate != null) {
            stats.put("startDate", startDate.toString());
            stats.put("endDate", endDate.toString());
        }
        stats.put("sent", successful);
        stats.put("responses", responseRepository.countAllResponsesByUserId(userId));
        return stats;
    }

    /**
     * Email summary for the Email Tracking "Email Summary" view: the total
     * number of logged emails plus their status breakdown (SENT, FAILED, ...).
     * With no dates the summary covers all time. The same email_logs.sent_at
     * timestamp and inclusive day boundaries are used as getTrackingStats, so
     * a summary and the tracking stats always agree for an identical range.
     */
    public Map<String, Object> getEmailSummary(LocalDate startDate, LocalDate endDate) {
        if ((startDate == null) != (endDate == null)) {
            throw new IllegalArgumentException("Both startDate and endDate are required for date filtering.");
        }
        if (startDate != null && startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("Start date must be on or before end date.");
        }

        Long userId = currentUserService.getCurrentUserId();
        List<EmailLogRepository.StatusCountRow> rows;
        if (startDate != null) {
            LocalDateTime rangeStart = startDate.atStartOfDay();
            LocalDateTime rangeEnd = endDate.plusDays(1).atStartOfDay();
            rows = emailLogRepository.countGroupedByStatusBetweenAndUserId(userId, rangeStart, rangeEnd);
        } else {
            rows = emailLogRepository.countGroupedByStatusByUserId(userId);
        }

        Map<String, Long> countsByStatus = new LinkedHashMap<>();
        long total = 0;
        for (EmailLogRepository.StatusCountRow row : rows) {
            String status = row.getStatus() == null || row.getStatus().isBlank()
                    ? "UNKNOWN"
                    : row.getStatus().trim().toUpperCase(Locale.ROOT);
            countsByStatus.merge(status, row.getCnt(), Long::sum);
            total += row.getCnt();
        }

        List<Map<String, Object>> statusCounts = new ArrayList<>();
        for (Map.Entry<String, Long> entry : countsByStatus.entrySet()) {
            long count = entry.getValue();
            Map<String, Object> item = new HashMap<>();
            item.put("status", entry.getKey());
            item.put("count", count);
            item.put("percentage", total > 0 ? Math.round((count * 100.0) / total) : 0L);
            statusCounts.add(item);
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("startDate", startDate != null ? startDate.toString() : null);
        summary.put("endDate", endDate != null ? endDate.toString() : null);
        summary.put("total", total);
        summary.put("successful", countsByStatus.getOrDefault("SENT", 0L));
        summary.put("failed", countsByStatus.getOrDefault("FAILED", 0L));
        summary.put("statusCounts", statusCounts);
        return summary;
    }

    public static class SendJob {
        public final Long campaignId;
        public volatile boolean running = true;
        public volatile int total = 0;
        public volatile int processed = 0;
        public volatile int sent = 0;
        public volatile int failed = 0;
        public volatile int skipped = 0;
        public volatile String error;
        public volatile BulkCampaignResponse result;

        public SendJob(Long campaignId) { this.campaignId = campaignId; }
    }

    private void executeCampaignSend(Long campaignId, Long userId, CurrentUserService.SmtpCredentials creds,
                                     SendCampaignRequest request, SendJob job) {
        BulkCampaignResponse summary = new BulkCampaignResponse();

        try {
            Campaign campaign = getOwnedCampaign(campaignId, userId);
            summary.setCampaignId(campaign.getId());
            summary.setCampaignName(campaign.getCampaignName());

            JavaMailSender userMailSender = userMailSenderFactory.createGmailSender(
                    creds.sendingEmail(), creds.gmailAppPassword());
            String fromAddress = creds.sendingEmail();

            int sendingLimit = (campaign.getSendingLimit() != null && campaign.getSendingLimit() > 0)
                    ? campaign.getSendingLimit() : Integer.MAX_VALUE;
            int delaySeconds = (campaign.getDelayBetweenEmails() != null && campaign.getDelayBetweenEmails() > 0)
                    ? campaign.getDelayBetweenEmails() : 5;

            logger.info("[Campaign {}] Sending limit: {}, delay between emails: {}s",
                    campaignId,
                    sendingLimit == Integer.MAX_VALUE ? "UNLIMITED" : sendingLimit,
                    delaySeconds);

            List<SendCampaignRequest.Recipient> queue = new ArrayList<>();
            Set<String> seenEmails = new HashSet<>();

            for (SendCampaignRequest.Recipient item : request.getRecipients()) {
                if (item == null || item.getBuyerId() == null) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(null, null,
                            item != null ? item.getEmail() : null, "SKIPPED", "Missing buyerId"));
                    continue;
                }

                Buyer buyer = buyerRepository.findByIdAndUserId(item.getBuyerId(), userId).orElse(null);
                if (buyer == null) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(item.getBuyerId(), null, item.getEmail(), "SKIPPED", "Buyer not found"));
                    continue;
                }

                String email = item.getEmail() != null ? item.getEmail().trim().toLowerCase() : "";
                if (email.isEmpty()) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(buyer, email, "SKIPPED", "No email address provided"));
                    continue;
                }
                if (!EMAIL_PATTERN.matcher(email).matches()) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(buyer, email, "SKIPPED", "Invalid email format: " + email));
                    continue;
                }
                if (!seenEmails.add(email)) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(buyer.getId(), buyer.getBuyerName(), email, "SKIPPED", "Duplicate email in recipient list"));
                    continue;
                }
                if (emailLogRepository.existsByBuyerIdAndCampaignIdAndStatusAndUserId(buyer.getId(), campaignId, "SENT", userId)) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(buyer.getId(), buyer.getBuyerName(), email, "SKIPPED",
                            "Already sent this campaign - duplicate prevention"));
                    continue;
                }
                if (queue.size() >= sendingLimit) {
                    summary.setTotalSkipped(summary.getTotalSkipped() + 1);
                    summary.getResults().add(RecipientResult.of(buyer.getId(), buyer.getBuyerName(), email, "SKIPPED",
                            "Campaign sending limit reached (" + sendingLimit + ")"));
                    continue;
                }

                item.setEmail(email);
                queue.add(item);
            }

            summary.setTotalEligible(queue.size());
            job.total = queue.size();
            logger.info("[Campaign {}] Validated recipients: eligible={} skipped={}", campaignId, queue.size(), summary.getTotalSkipped());

            for (int i = 0; i < queue.size(); i++) {
                SendCampaignRequest.Recipient item = queue.get(i);
                Buyer buyer = buyerRepository.findByIdAndUserId(item.getBuyerId(), userId).orElse(null);
                if (buyer == null) {
                    continue;
                }

                summary.setTotalAttempted(summary.getTotalAttempted() + 1);

                String productName = buyer.getProductName() != null ? buyer.getProductName()
                        : (campaign.getProductName() != null ? campaign.getProductName() : "");
                String subject = personalizeTextFull(campaign.getEmailSubject(), buyer.getBuyerName(), buyer.getCompanyName(), productName, buyer.getCountry());
                String body = personalizeTextFull(campaign.getEmailBody(), buyer.getBuyerName(), buyer.getCompanyName(), productName, buyer.getCountry());

                EmailLog emailLog = new EmailLog();
                emailLog.setUserId(userId);
                emailLog.setBuyerId(buyer.getId());
                emailLog.setCampaignId(campaign.getId());
                emailLog.setEmail(item.getEmail());
                emailLog.setSubject(subject);

                try {
                    MimeMessage sentMessage = sendMimeWithAttachment(userMailSender, fromAddress, item.getEmail(), subject, body, campaign);

                    emailLog.setStatus("SENT");
                    emailLog.setSentAt(LocalDateTime.now());
                    emailLog.setMessageId(readMessageId(sentMessage));
                    emailLogRepository.save(emailLog);

                    buyer.setEmailStatus("CONTACTED");
                    buyer.setContactedAt(LocalDateTime.now());
                    buyerRepository.save(buyer);

                    summary.setTotalSent(summary.getTotalSent() + 1);
                    summary.getResults().add(RecipientResult.of(buyer.getId(), buyer.getBuyerName(), item.getEmail(), "SENT", "Delivered"));
                    summary.getDetails().add("SENT buyerId=" + buyer.getId() + " " + item.getEmail());
                    logger.info("[Campaign {}] SENT {}/{} buyerId={} email={}", campaignId, i + 1, queue.size(), buyer.getId(), item.getEmail());

                } catch (Exception e) {
                    String rootCause = getRootCauseMessage(e);
                    logger.error("[Campaign {}] FAILED buyerId={} email={} SMTP root cause: {}",
                            campaignId, buyer.getId(), item.getEmail(), rootCause, e);
                    emailLog.setStatus("FAILED");
                    emailLog.setSentAt(LocalDateTime.now());
                    emailLog.setErrorMessage("SMTP error: " + rootCause);
                    emailLogRepository.save(emailLog);

                    summary.setTotalFailed(summary.getTotalFailed() + 1);
                    summary.getResults().add(RecipientResult.of(buyer.getId(), buyer.getBuyerName(), item.getEmail(), "FAILED", "SMTP error: " + rootCause));
                    summary.getDetails().add("FAILED buyerId=" + buyer.getId() + " " + item.getEmail() + " error=" + rootCause);
                }

                job.processed = i + 1;
                job.sent = summary.getTotalSent();
                job.failed = summary.getTotalFailed();
                job.skipped = summary.getTotalSkipped();

                if (i < queue.size() - 1) {
                    try {
                        Thread.sleep(delaySeconds * 1000L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        logger.warn("[Campaign {}] INTERRUPTED after buyerId={}", campaignId, buyer.getId());
                        break;
                    }
                }
            }

            logger.info("====================================================================");
            logger.info("[Campaign {}] FRONTEND SEND COMPLETE: eligible={} attempted={} sent={} failed={} skipped={}",
                    campaignId, summary.getTotalEligible(), summary.getTotalAttempted(),
                    summary.getTotalSent(), summary.getTotalFailed(), summary.getTotalSkipped());
            logger.info("====================================================================");

            summary.setCompletedAt(LocalDateTime.now());
            job.result = summary;

        } catch (Exception e) {
            String rootCause = getRootCauseMessage(e);
            logger.error("[Campaign {}] SEND ABORTED: {}", campaignId, rootCause, e);
            summary.getDetails().add("ABORTED: " + rootCause);
            job.error = rootCause;
            job.result = summary;
        } finally {
            job.running = false;
            activeCampaigns.remove(campaignId);
            logger.info("[Campaign {}] Campaign lock released", campaignId);
        }
    }

    private MimeMessage sendMimeWithAttachment(JavaMailSender userMailSender, String fromAddress,
                                               String toEmail, String subject, String body, Campaign campaign)
            throws MessagingException {
        MimeMessage message = userMailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true);
        helper.setFrom(fromAddress);
        helper.setTo(toEmail);
        helper.setSubject(subject);
        helper.setText(ensureHtmlBody(body), true);

        if (campaign.getAttachmentPath() != null && !campaign.getAttachmentPath().isEmpty()) {
            Path attachmentPath = Paths.get(campaign.getAttachmentPath());
            if (Files.exists(attachmentPath)) {
                FileSystemResource resource = new FileSystemResource(attachmentPath.toFile());
                String attachmentName = campaign.getAttachmentName() != null
                        ? campaign.getAttachmentName()
                        : attachmentPath.getFileName().toString();
                helper.addAttachment(attachmentName, resource);
            } else {
                logger.warn("Attachment file not found at: {}", campaign.getAttachmentPath());
            }
        }

        userMailSender.send(message);
        return message;
    }

    private Campaign getOwnedCampaign(Long campaignId, Long userId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found with id: " + campaignId));
        if (!userId.equals(campaign.getUserId())) {
            throw new AccessDeniedException("You do not have permission to access this campaign");
        }
        return campaign;
    }

    private Buyer getOwnedBuyer(Long buyerId, Long userId) {
        Buyer buyer = buyerRepository.findById(buyerId)
                .orElseThrow(() -> new ResourceNotFoundException("Buyer not found with id: " + buyerId));
        if (!userId.equals(buyer.getUserId())) {
            throw new AccessDeniedException("You do not have permission to access this buyer");
        }
        return buyer;
    }

    private String readMessageId(MimeMessage message) {
        try {
            return message.getMessageID();
        } catch (MessagingException e) {
            logger.warn("Could not read Message-ID after send: {}", e.getMessage());
            return null;
        }
    }
}
