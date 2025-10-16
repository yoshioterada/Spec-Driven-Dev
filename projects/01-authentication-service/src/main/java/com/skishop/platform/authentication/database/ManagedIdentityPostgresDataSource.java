package com.skishop.platform.authentication.database;

import com.skishop.platform.authentication.config.database.ManagedIdentityDatabaseProperties;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import org.postgresql.PGProperty;
import org.postgresql.ds.PGSimpleDataSource;

public class ManagedIdentityPostgresDataSource extends PGSimpleDataSource {

    private final AzurePostgresAccessTokenProvider accessTokenProvider;

    public ManagedIdentityPostgresDataSource(
            AzurePostgresAccessTokenProvider accessTokenProvider, ManagedIdentityDatabaseProperties properties) {
        this.accessTokenProvider = Objects.requireNonNull(accessTokenProvider, "accessTokenProvider must not be null");
        Objects.requireNonNull(properties, "properties must not be null");

        setServerNames(new String[] {properties.getHost()});
        setPortNumbers(new int[] {properties.getPort()});
        setDatabaseName(properties.getDatabase());
        setUser(properties.getUser());
        setSslMode(properties.getSslMode());
        setSsl(true);
        setApplicationName("authentication-service");
        try {
            // Azure Database for PostgreSQL expects GSS encryption disabled when using TLS
            setProperty(PGProperty.GSS_ENC_MODE.getName(), "disable");
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to configure PostgreSQL datasource property", e);
        }
        setLoginTimeout(10);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return super.getConnection(getUser(), accessTokenProvider.getTokenValue());
    }

    @Override
    public Connection getConnection(String user, String password) throws SQLException {
        return super.getConnection(user, accessTokenProvider.getTokenValue());
    }
}
