package com.arthmatic.shumelahire.service.jobboard;

import com.microsoft.graph.models.FieldValueSet;
import com.microsoft.graph.models.ListItem;
import com.microsoft.graph.serviceclient.GraphServiceClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * The real implementation of {@link SharePointGateway}, talking to Microsoft Graph.
 *
 * <p>{@code @ConditionalOnProperty} on {@code microsoft.enabled} — safe to depend on {@link
 * GraphServiceClient} directly as a constructor parameter, because Spring only ever constructs
 * this bean when that one already exists (see {@code MicrosoftGraphConfig}).
 */
@Component
@ConditionalOnProperty(name = "microsoft.enabled", havingValue = "true")
public class GraphSharePointGateway implements SharePointGateway {

    private final GraphServiceClient graphServiceClient;

    public GraphSharePointGateway(GraphServiceClient graphServiceClient) {
        this.graphServiceClient = graphServiceClient;
    }

    @Override
    public String createListItem(String siteId, String listId, Map<String, Object> fields) {
        FieldValueSet fieldValueSet = new FieldValueSet();
        fieldValueSet.setAdditionalData(new HashMap<>(fields));

        ListItem listItem = new ListItem();
        listItem.setFields(fieldValueSet);

        ListItem created = graphServiceClient.sites().bySiteId(siteId)
                .lists().byListId(listId)
                .items().post(listItem);

        return created != null ? created.getId() : null;
    }

    @Override
    public void deleteListItem(String siteId, String listId, String itemId) {
        graphServiceClient.sites().bySiteId(siteId)
                .lists().byListId(listId)
                .items().byListItemId(itemId)
                .delete();
    }

    @Override
    public Map<String, Object> getListItem(String siteId, String listId, String itemId) {
        ListItem item = graphServiceClient.sites().bySiteId(siteId)
                .lists().byListId(listId)
                .items().byListItemId(itemId)
                .get();

        if (item == null || item.getFields() == null || item.getFields().getAdditionalData() == null) {
            return Map.of();
        }
        return item.getFields().getAdditionalData();
    }
}
