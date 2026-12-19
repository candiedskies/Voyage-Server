package net.server.admin;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import net.server.PlayerStorage;
import net.server.Server;
import net.server.world.World;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminServerPublicStatusTest {
    @Test
    void publicStatusReturnsOnlySafeFieldsWithoutAdminSignIn() throws Exception {
        HttpExchange exchange = exchange("GET");
        ByteArrayOutputStream body = (ByteArrayOutputStream) exchange.getResponseBody();
        Server server = mock(Server.class);
        World firstWorld = mock(World.class);
        World secondWorld = mock(World.class);
        PlayerStorage firstPlayers = mock(PlayerStorage.class);
        PlayerStorage secondPlayers = mock(PlayerStorage.class);
        when(server.isOnline()).thenReturn(true);
        when(server.getWorlds()).thenReturn(List.of(firstWorld, secondWorld));
        when(firstWorld.getPlayerStorage()).thenReturn(firstPlayers);
        when(secondWorld.getPlayerStorage()).thenReturn(secondPlayers);
        when(firstPlayers.getSize()).thenReturn(3);
        when(secondPlayers.getSize()).thenReturn(4);

        try (MockedStatic<Server> servers = mockStatic(Server.class)) {
            servers.when(Server::getInstance).thenReturn(server);

            AdminServer.api(exchange, "/public/status");
        }

        verify(exchange).sendResponseHeaders(eq(200), anyLong());
        Map<?, ?> response = (Map<?, ?>) Json.parse(body.toString(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(Set.of("online", "playerCount", "checkedAt"), response.keySet());
        assertEquals(true, response.get("online"));
        assertEquals(7, ((Number) response.get("playerCount")).intValue());
        assertInstanceOf(String.class, response.get("checkedAt"));
        assertDoesNotThrow(() -> Instant.parse((String) response.get("checkedAt")));
    }

    @Test
    void existingAdminStatusStillRequiresSignIn() throws Exception {
        HttpExchange exchange = exchange("GET");
        ByteArrayOutputStream body = (ByteArrayOutputStream) exchange.getResponseBody();

        AdminServer.api(exchange, "/status");

        verify(exchange).sendResponseHeaders(eq(401), anyLong());
        assertEquals(Map.of("error", "Sign in."),
                Json.parse(body.toString(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void publicStatusDoesNotExposeInternalErrors() throws Exception {
        HttpExchange exchange = exchange("GET");
        ByteArrayOutputStream body = (ByteArrayOutputStream) exchange.getResponseBody();
        Server server = mock(Server.class);
        when(server.getWorlds()).thenThrow(new IllegalStateException("internal server detail"));

        try (MockedStatic<Server> servers = mockStatic(Server.class)) {
            servers.when(Server::getInstance).thenReturn(server);

            AdminServer.api(exchange, "/public/status");
        }

        verify(exchange).sendResponseHeaders(eq(500), anyLong());
        assertEquals(Map.of("error", "Status unavailable."),
                Json.parse(body.toString(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static HttpExchange exchange(String method) {
        HttpExchange exchange = mock(HttpExchange.class);
        when(exchange.getRequestMethod()).thenReturn(method);
        when(exchange.getRequestHeaders()).thenReturn(new Headers());
        when(exchange.getResponseHeaders()).thenReturn(new Headers());
        when(exchange.getResponseBody()).thenReturn(new ByteArrayOutputStream());
        return exchange;
    }
}
