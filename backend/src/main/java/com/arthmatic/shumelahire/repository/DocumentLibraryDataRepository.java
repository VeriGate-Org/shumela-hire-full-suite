package com.arthmatic.shumelahire.repository;

import com.arthmatic.shumelahire.entity.DocumentLibraryCategory;
import com.arthmatic.shumelahire.entity.DocumentLibraryItem;

import java.util.List;
import java.util.Optional;

/**
 * Storage-agnostic repository interface for the DocumentLibraryItem entity.
 * <p>
 * Implementations:
 * <ul>
 *   <li>{@code DynamoDocumentLibraryRepository} -- DynamoDB single-table design (serverless)</li>
 * </ul>
 */
public interface DocumentLibraryDataRepository {

    Optional<DocumentLibraryItem> findById(String id);

    DocumentLibraryItem save(DocumentLibraryItem entity);

    List<DocumentLibraryItem> findAll();

    /** Active items in a category, newest first. */
    List<DocumentLibraryItem> findActiveByCategory(DocumentLibraryCategory category);
}
