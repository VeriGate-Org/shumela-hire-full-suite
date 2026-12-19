package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;

/**
 * The outcome of a delinquent-register check (register #17).
 *
 * <p>Deliberately carries only the matched entry's own fields and, when matched, the candidate's
 * ID document — never the CV or any other attachment. This is the concrete guard the near-miss
 * IDC described needs: whoever resolves a match must not be handed the full document list.
 */
public class DelinquentRegisterCheckResult {

    private boolean matched;
    private String idNumber;
    private String matchedName;
    private String matchedCategory;
    private String matchedReason;
    private DocumentResponse idDocument;

    public static DelinquentRegisterCheckResult clear(String idNumber) {
        DelinquentRegisterCheckResult result = new DelinquentRegisterCheckResult();
        result.matched = false;
        result.idNumber = idNumber;
        return result;
    }

    public static DelinquentRegisterCheckResult match(DelinquentRegisterEntry entry, DocumentResponse idDocument) {
        DelinquentRegisterCheckResult result = new DelinquentRegisterCheckResult();
        result.matched = true;
        result.idNumber = entry.getIdNumber();
        result.matchedName = entry.getName();
        result.matchedCategory = entry.getCategory();
        result.matchedReason = entry.getReason();
        result.idDocument = idDocument;
        return result;
    }

    public boolean isMatched() { return matched; }
    public void setMatched(boolean matched) { this.matched = matched; }

    public String getIdNumber() { return idNumber; }
    public void setIdNumber(String idNumber) { this.idNumber = idNumber; }

    public String getMatchedName() { return matchedName; }
    public void setMatchedName(String matchedName) { this.matchedName = matchedName; }

    public String getMatchedCategory() { return matchedCategory; }
    public void setMatchedCategory(String matchedCategory) { this.matchedCategory = matchedCategory; }

    public String getMatchedReason() { return matchedReason; }
    public void setMatchedReason(String matchedReason) { this.matchedReason = matchedReason; }

    public DocumentResponse getIdDocument() { return idDocument; }
    public void setIdDocument(DocumentResponse idDocument) { this.idDocument = idDocument; }
}
