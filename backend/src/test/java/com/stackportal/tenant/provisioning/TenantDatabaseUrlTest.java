package com.stackportal.tenant.provisioning;

import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class TenantDatabaseUrlTest {
    @Test
    void preservesSslOptionsForNewTenantDatabase() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn("jdbc:postgresql://db.example:5432/master?sslmode=require");
        TenantDatabaseProvisioner provisioner = new TenantDatabaseProvisioner(source);
        assertEquals("jdbc:postgresql://db.example:5432/tenant_shop?sslmode=require", provisioner.buildJdbcUrl("tenant_shop"));
    }
}
