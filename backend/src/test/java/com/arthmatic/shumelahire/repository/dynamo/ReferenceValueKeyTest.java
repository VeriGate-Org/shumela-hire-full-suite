package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.ReferenceListType;
import com.arthmatic.shumelahire.entity.ReferenceValue;
import com.arthmatic.shumelahire.repository.dynamo.items.ReferenceValueItem;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The keys a reference value is stored under.
 *
 * <p>Register #139. <b>The tenant has to be in both GSI partition keys</b>, and that is not a
 * theoretical concern: {@code DynamoDepartmentRepository} carries a comment about the time it was
 * not, when a GSI keyed on active-status alone returned every active department in the table and
 * <em>one customer's dropdown listed another customer's organisational structure</em>.
 *
 * <p>A reference list is precisely that shape of data. uThukela grades on {@code B3/C1/C2/C3} and
 * IDC on {@code A/M/M1/P/S Band}; a key that forgot the tenant would put one in front of the other.
 * These assert the construction directly, because the failure is invisible until there are two
 * tenants and then it is a client-facing incident.
 */
class ReferenceValueKeyTest {

    /**
     * toItem is protected; the keys it builds are the thing under test.
     *
     * <p>The base repository resolves a table in its constructor, so the enhanced client is mocked
     * rather than null. Nothing here touches DynamoDB — key construction is pure string work, and
     * that is exactly why it is worth asserting directly.
     */
    private ReferenceValueItem itemFor(ReferenceValue value) throws Exception {
        var enhanced = org.mockito.Mockito.mock(
                software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient.class);
        org.mockito.Mockito.when(enhanced.table(org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.<software.amazon.awssdk.enhanced.dynamodb.TableSchema<ReferenceValueItem>>any()))
                .thenReturn(org.mockito.Mockito.mock(
                        software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable.class));

        DynamoReferenceValueRepository repo =
                new DynamoReferenceValueRepository(null, enhanced, "reference-value-test");
        Method toItem = DynamoReferenceValueRepository.class
                .getDeclaredMethod("toItem", ReferenceValue.class);
        toItem.setAccessible(true);
        return (ReferenceValueItem) toItem.invoke(repo, value);
    }

    private ReferenceValue value(String tenant, ReferenceListType type, String v, int order) {
        ReferenceValue rv = new ReferenceValue(type, v, null, order);
        rv.setTenantId(tenant);
        rv.setId("rv-1");
        rv.setCreatedAt(LocalDateTime.now());
        rv.setUpdatedAt(LocalDateTime.now());
        return rv;
    }

    @Test
    @DisplayName("Both GSI partition keys name the tenant")
    void bothIndexesAreTenantScoped() throws Exception {
        ReferenceValueItem item = itemFor(value("idc", ReferenceListType.JOB_GRADE, "P-Band", 1));

        assertTrue(item.getGsi1pk().contains("idc"), item.getGsi1pk());
        assertTrue(item.getGsi4pk().contains("idc"), item.getGsi4pk());
        assertEquals("TENANT#idc", item.getPk());
    }

    @Test
    @DisplayName("Two tenants with the same grade never share a key")
    void tenantsDoNotCollide() throws Exception {
        ReferenceValueItem idc = itemFor(value("idc", ReferenceListType.JOB_GRADE, "C4", 1));
        ReferenceValueItem uthukela = itemFor(value("uthukela", ReferenceListType.JOB_GRADE, "C4", 1));

        // Both tenants really do use C-prefixed grades today, so this collision is reachable.
        assertNotEquals(idc.getGsi1pk(), uthukela.getGsi1pk());
        assertNotEquals(idc.getGsi4pk(), uthukela.getGsi4pk());
    }

    @Test
    @DisplayName("Two lists in one tenant never share a key either")
    void listsDoNotCollide() throws Exception {
        ReferenceValueItem grade = itemFor(value("idc", ReferenceListType.JOB_GRADE, "Sandton", 1));
        ReferenceValueItem location = itemFor(value("idc", ReferenceListType.WORK_LOCATION, "Sandton", 1));

        assertNotEquals(grade.getGsi1pk(), location.getGsi1pk());
        assertNotEquals(grade.getGsi4pk(), location.getGsi4pk());
    }

    @Test
    @DisplayName("Display order sorts numerically, so 2 comes before 10")
    void orderIsPaddedForSorting() throws Exception {
        ReferenceValueItem second = itemFor(value("idc", ReferenceListType.JOB_GRADE, "M Band", 2));
        ReferenceValueItem tenth = itemFor(value("idc", ReferenceListType.JOB_GRADE, "S Band", 10));

        // A sort key is compared as a string: unpadded, "10" sorts before "2" and a list of grades
        // reads back in an order that looks like a data fault.
        assertTrue(second.getGsi1sk().compareTo(tenth.getGsi1sk()) < 0,
                second.getGsi1sk() + " should sort before " + tenth.getGsi1sk());
    }

    @Test
    @DisplayName("Surrounding space is trimmed before it becomes part of a key")
    void valuesAreTrimmed() throws Exception {
        ReferenceValueItem item = itemFor(value("idc", ReferenceListType.JOB_GRADE, "  P-Band  ", 1));

        assertEquals("P-Band", item.getValue());
        assertTrue(item.getGsi4pk().endsWith("#P-Band"), item.getGsi4pk());
    }

    @Test
    @DisplayName("Every list type produces a distinct key prefix")
    void everyListTypeIsDistinct() throws Exception {
        List<String> keys = java.util.Arrays.stream(ReferenceListType.values())
                .map(t -> {
                    try {
                        return itemFor(value("idc", t, "same", 1)).getGsi1pk();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                })
                .toList();

        assertEquals(ReferenceListType.values().length, keys.stream().distinct().count(),
                "two list types share a partition key: " + keys);
    }
}
