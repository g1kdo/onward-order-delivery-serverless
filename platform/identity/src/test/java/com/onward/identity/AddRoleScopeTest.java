package com.onward.identity;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AddRoleScopeTest {

    @Test
    void ridersGetTheRiderScope() {
        assertEquals("onward/rider", AddRoleScope.scopeFor(List.of("riders")));
    }

    @Test
    void everyoneElseIsACustomer() {
        assertEquals("onward/customer", AddRoleScope.scopeFor(List.of("customers")));
        assertEquals("onward/customer", AddRoleScope.scopeFor(List.of()));
        assertEquals("onward/customer", AddRoleScope.scopeFor(List.of("eu-west-1_abc_Google"))); // federated group
    }
}
