package com.exportautomation.service;

import com.exportautomation.dto.CsvImportResult;
import com.exportautomation.dto.CreateBuyerRequest;
import com.exportautomation.dto.UpdateBuyerRequest;
import com.exportautomation.entity.Buyer;
import com.exportautomation.exception.DuplicateResourceException;
import com.exportautomation.exception.ResourceNotFoundException;
import com.exportautomation.repository.BuyerRepository;
import com.exportautomation.repository.CampaignRecipientExclusionRepository;
import com.exportautomation.security.CurrentUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class BuyerService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    @Autowired
    private BuyerRepository buyerRepository;

    @Autowired
    private CampaignRecipientExclusionRepository exclusionRepository;

    @Autowired
    private CurrentUserService currentUserService;

    public List<Buyer> getAllBuyers() {
        return buyerRepository.findByUserId(currentUserService.getCurrentUserId());
    }

    public Buyer getBuyerById(Long id) {
        Long userId = currentUserService.getCurrentUserId();
        Buyer buyer = buyerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Buyer not found with id: " + id));
        if (!userId.equals(buyer.getUserId())) {
            throw new AccessDeniedException("You do not have permission to access this buyer");
        }
        return buyer;
    }

    @Transactional
    public Buyer createBuyer(CreateBuyerRequest request) {
        Long userId = currentUserService.getCurrentUserId();
        String normalizedEmail = normalizeEmail(request.getEmail());
        validateEmailFormat(normalizedEmail);
        validateRequiredFields(request.getBuyerName(), request.getCompanyName(),
                normalizedEmail, request.getCountry(), request.getProductName());

        if (buyerRepository.existsByEmailIgnoreCaseAndUserId(normalizedEmail, userId)) {
            throw new DuplicateResourceException("A buyer with this email already exists: " + normalizedEmail);
        }

        Buyer buyer = mapCreateRequestToEntity(request);
        buyer.setUserId(userId);
        buyer.setEmail(normalizedEmail);
        return buyerRepository.save(buyer);
    }

    @Transactional
    public Buyer updateBuyer(Long id, UpdateBuyerRequest request) {
        Long userId = currentUserService.getCurrentUserId();
        Buyer existing = getBuyerById(id);

        String normalizedEmail = normalizeEmail(request.getEmail());
        validateEmailFormat(normalizedEmail);
        validateRequiredFields(request.getBuyerName(), request.getCompanyName(),
                normalizedEmail, request.getCountry(), request.getProductName());

        if (buyerRepository.existsByEmailIgnoreCaseAndIdNotAndUserId(normalizedEmail, id, userId)) {
            throw new DuplicateResourceException("Another buyer already uses this email: " + normalizedEmail);
        }

        existing.setBuyerName(request.getBuyerName().trim());
        existing.setCompanyName(request.getCompanyName().trim());
        existing.setEmail(normalizedEmail);
        existing.setWebsite(request.getWebsite() != null ? request.getWebsite().trim() : null);
        existing.setCountry(request.getCountry().trim());
        // Location is only overwritten when the request actually carries it, so a
        // partial update never wipes a city/state discovered by buyer search.
        if (request.getState() != null) {
            existing.setState(request.getState().isBlank() ? null : request.getState().trim());
        }
        if (request.getCity() != null) {
            existing.setCity(request.getCity().isBlank() ? null : request.getCity().trim());
        }
        existing.setSourcePlatform(request.getSourcePlatform() != null ? request.getSourcePlatform().trim() : null);
        existing.setBusinessType(request.getBusinessType() != null ? request.getBusinessType().trim() : null);
        existing.setSourceUrl(request.getSourceUrl() != null ? request.getSourceUrl().trim() : null);
        existing.setProductName(request.getProductName().trim());
        existing.setClassification(request.getClassification() != null ? request.getClassification().trim() : null);
        existing.setEmailStatus(request.getEmailStatus() != null ? request.getEmailStatus().trim() : null);

        return buyerRepository.save(existing);
    }

    @Transactional
    public void deleteBuyer(Long id) {
        Long userId = currentUserService.getCurrentUserId();
        Buyer existing = getBuyerById(id);
        exclusionRepository.deleteByBuyerIdAndUserId(id, userId);
        buyerRepository.delete(existing);
    }

    public List<Buyer> searchBuyers(String keyword) {
        return buyerRepository.searchByKeywordAndUserId(currentUserService.getCurrentUserId(), keyword);
    }

    public List<Buyer> getBuyersByCountry(String country) {
        return buyerRepository.findByUserIdAndCountryIgnoreCase(currentUserService.getCurrentUserId(), country);
    }

    public List<Buyer> getBuyersByClassification(String classification) {
        return buyerRepository.findByUserIdAndClassificationIgnoreCase(currentUserService.getCurrentUserId(), classification);
    }

    public List<Buyer> getBuyersByStatus(String status) {
        return buyerRepository.findByUserIdAndEmailStatusIgnoreCase(currentUserService.getCurrentUserId(), status);
    }

    public List<Buyer> getBuyersBySourcePlatform(String sourcePlatform) {
        return buyerRepository.findByUserIdAndSourcePlatformIgnoreCase(currentUserService.getCurrentUserId(), sourcePlatform);
    }

    public List<Buyer> getBuyersByBusinessType(String businessType) {
        return buyerRepository.findByUserIdAndBusinessTypeIgnoreCase(currentUserService.getCurrentUserId(), businessType);
    }

    public List<Buyer> getBuyersByProductName(String productName) {
        return buyerRepository.findByUserIdAndProductNameIgnoreCase(currentUserService.getCurrentUserId(), productName);
    }

    @Transactional
    public CsvImportResult importCsv(MultipartFile file) {
        Long userId = currentUserService.getCurrentUserId();
        CsvImportResult result = new CsvImportResult();

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("No file provided or file is empty");
        }

        String filename = file.getOriginalFilename();
        if (filename == null || (!filename.endsWith(".csv") && !filename.endsWith(".CSV"))) {
            throw new IllegalArgumentException("File must be a CSV file");
        }

        Set<String> importedEmailsInBatch = new HashSet<>();
        List<String[]> rows = parseCsv(file);
        result.setTotalRecords(rows.size());

        for (int i = 0; i < rows.size(); i++) {
            int rowNum = i + 2;
            String[] row = rows.get(i);

            if (row.length < 9) {
                result.setInvalid(result.getInvalid() + 1);
                result.addRejectedRow(rowNum, row.length > 2 ? row[2] : "N/A",
                        "Missing required columns (expected 9, got " + row.length + ")");
                continue;
            }

            String buyerName = safeTrim(row[0]);
            String companyName = safeTrim(row[1]);
            String email = normalizeEmail(row[2]);
            String website = safeTrim(row[3]);
            String country = safeTrim(row[4]);
            String sourcePlatform = safeTrim(row[5]);
            String sourceUrl = safeTrim(row[6]);
            String businessType = safeTrim(row[7]);
            String productName = safeTrim(row[8]);

            if (buyerName.isEmpty() || companyName.isEmpty() || email.isEmpty()
                    || country.isEmpty() || productName.isEmpty()) {
                result.setInvalid(result.getInvalid() + 1);
                result.addRejectedRow(rowNum, email.isEmpty() ? "N/A" : email,
                        "Missing required fields (buyerName, companyName, email, country, productName are required)");
                continue;
            }

            if (!EMAIL_PATTERN.matcher(email).matches()) {
                result.setInvalid(result.getInvalid() + 1);
                result.addRejectedRow(rowNum, email, "Invalid email format");
                continue;
            }

            if (buyerRepository.existsByEmailIgnoreCaseAndUserId(email, userId)) {
                result.setDuplicates(result.getDuplicates() + 1);
                result.addRejectedRow(rowNum, email, "Duplicate email already exists in database");
                continue;
            }

            if (importedEmailsInBatch.contains(email)) {
                result.setDuplicates(result.getDuplicates() + 1);
                result.addRejectedRow(rowNum, email, "Duplicate email found within CSV file");
                continue;
            }

            Buyer buyer = new Buyer();
            buyer.setUserId(userId);
            buyer.setBuyerName(buyerName);
            buyer.setCompanyName(companyName);
            buyer.setEmail(email);
            buyer.setWebsite(website.isEmpty() ? null : website);
            buyer.setCountry(country);
            buyer.setSourcePlatform(sourcePlatform.isEmpty() ? null : sourcePlatform);
            buyer.setSourceUrl(sourceUrl.isEmpty() ? null : sourceUrl);
            buyer.setBusinessType(businessType.isEmpty() ? null : businessType);
            buyer.setProductName(productName);

            buyerRepository.save(buyer);
            importedEmailsInBatch.add(email);
            result.setImported(result.getImported() + 1);
        }

        return result;
    }

    private List<String[]> parseCsv(MultipartFile file) {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {

            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.trim().isEmpty()) {
                throw new IllegalArgumentException("CSV file is empty or has no header row");
            }

            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                rows.add(parseCsvLine(line));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read CSV file: " + e.getMessage());
        }
        return rows;
    }

    private String[] parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    fields.add(current.toString());
                    current = new StringBuilder();
                } else {
                    current.append(c);
                }
            }
        }
        fields.add(current.toString());
        return fields.toArray(new String[0]);
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        return email.trim().toLowerCase();
    }

    private String safeTrim(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private void validateEmailFormat(String email) {
        if (email == null || email.isEmpty()) {
            throw new IllegalArgumentException("Email must not be null or empty");
        }
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("Invalid email format: " + email);
        }
    }

    private void validateRequiredFields(String buyerName, String companyName, String email,
                                         String country, String productName) {
        if (buyerName == null || buyerName.trim().isEmpty()) {
            throw new IllegalArgumentException("Buyer name is required");
        }
        if (companyName == null || companyName.trim().isEmpty()) {
            throw new IllegalArgumentException("Company name is required");
        }
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Email is required");
        }
        if (country == null || country.trim().isEmpty()) {
            throw new IllegalArgumentException("Country is required");
        }
        if (productName == null || productName.trim().isEmpty()) {
            throw new IllegalArgumentException("Product name is required");
        }
    }

    private Buyer mapCreateRequestToEntity(CreateBuyerRequest request) {
        Buyer buyer = new Buyer();
        buyer.setBuyerName(request.getBuyerName().trim());
        buyer.setCompanyName(request.getCompanyName().trim());
        buyer.setWebsite(request.getWebsite() != null ? request.getWebsite().trim() : null);
        buyer.setCountry(request.getCountry().trim());
        buyer.setState(request.getState() != null && !request.getState().isBlank() ? request.getState().trim() : null);
        buyer.setCity(request.getCity() != null && !request.getCity().isBlank() ? request.getCity().trim() : null);
        buyer.setSourcePlatform(request.getSourcePlatform() != null ? request.getSourcePlatform().trim() : null);
        buyer.setBusinessType(request.getBusinessType() != null ? request.getBusinessType().trim() : null);
        buyer.setSourceUrl(request.getSourceUrl() != null ? request.getSourceUrl().trim() : null);
        buyer.setProductName(request.getProductName().trim());
        buyer.setClassification(request.getClassification() != null ? request.getClassification().trim() : null);
        buyer.setEmailStatus(request.getEmailStatus() != null ? request.getEmailStatus().trim() : null);
        return buyer;
    }
}
