package com.stackportal.controller.catalog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Runs the catalog flow against an explicitly supplied, disposable PostgreSQL tenant database. */
@EnabledIfSystemProperty(named = "inventory.disposable.url", matches = ".+")
class DisposableTenantInventoryFlowTest {
    @Test
    void fivePhonesWithThreeImeiDeliveriesLeaveTwoPending() {
        PurchaseOrderFlowTest.verifyFlow(
                System.getProperty("inventory.disposable.url"),
                System.getProperty("inventory.disposable.username"),
                System.getProperty("inventory.disposable.password"));
    }
}
