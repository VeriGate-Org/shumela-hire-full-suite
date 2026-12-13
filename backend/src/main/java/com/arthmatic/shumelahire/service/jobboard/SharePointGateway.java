package com.arthmatic.shumelahire.service.jobboard;

import java.util.Map;

/**
 * The three SharePoint list operations {@link SharePointConnector} actually needs, behind a
 * narrow interface rather than a direct {@code GraphServiceClient} dependency.
 *
 * <p>Two reasons for the seam. First, {@code GraphServiceClient} only exists as a Spring bean
 * when {@code microsoft.enabled=true} (today's default is false) — {@link SharePointConnector}
 * depends on this interface via {@code ObjectProvider} instead, so the app still starts with
 * Microsoft integration off. Second, the Graph SDK v6 surface is kiota-generated fluent builders
 * ({@code sites().bySiteId(id).lists().byListId(id).items()...}) that are awkward to mock
 * directly in a unit test; a plain interface with three methods is not.
 */
public interface SharePointGateway {

    /** Create a list item with the given field values. Returns the new item's id. */
    String createListItem(String siteId, String listId, Map<String, Object> fields);

    void deleteListItem(String siteId, String listId, String itemId);

    /** The field values of an existing list item. */
    Map<String, Object> getListItem(String siteId, String listId, String itemId);
}
