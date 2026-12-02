package com.relieflink.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class WebAuthenticationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void allFourDemoRolesCanSignInAndReadTheirSession() throws Exception {
        Map<String, String> accounts = Map.of(
                "resident", "RESIDENT",
                "rescue", "RESCUE_TEAM",
                "coordinator", "COORDINATOR",
                "center", "RELIEF_CENTER");

        for (Map.Entry<String, String> account : accounts.entrySet()) {
            String password = switch (account.getKey()) {
                case "resident" -> "resident123";
                case "rescue" -> "team123";
                case "coordinator" -> "relief123";
                case "center" -> "center123";
                default -> throw new IllegalStateException("Unexpected demo account");
            };
            String token = login(account.getKey(), password);
            mockMvc.perform(get("/api/auth/me").secure(true).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(result -> assertEquals(account.getValue(),
                            read(result).get("role").asText()));
        }
    }

    @Test
    void loginRequiresHttpsAndCorrectCredentials() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"resident\",\"password\":\"resident123\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/login").secure(true).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"resident\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiRejectsAnonymousRequestsAndCrossRoleActions() throws Exception {
        mockMvc.perform(get("/api/state").secure(true)).andExpect(status().isUnauthorized());

        String resident = login("resident", "resident123");
        String rescue = login("rescue", "team123");
        String coordinator = login("coordinator", "relief123");
        String center = login("center", "center123");

        mockMvc.perform(post("/api/resident/incidents").secure(true)
                        .header("Authorization", "Bearer " + rescue)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentType\":\"FLOOD\",\"location\":\"Galle\",\"severity\":\"HIGH\",\"people\":1}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/coordinator/incidents/INC-001/priority").secure(true)
                        .header("Authorization", "Bearer " + center)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"priority\":\"HIGH\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/teams/TEAM-A/availability").secure(true)
                        .header("Authorization", "Bearer " + resident)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"availability\":\"AVAILABLE\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/inventory/restock").secure(true)
                        .header("Authorization", "Bearer " + coordinator)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"WATER\",\"quantity\":2}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void residentIdentityComesFromTheSessionAndLogoutRevokesIt() throws Exception {
        String token = login("resident", "resident123");
        MvcResult created = mockMvc.perform(post("/api/resident/incidents").secure(true)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"incidentType\":\"FLOOD\",\"location\":\"Galle\",\"severity\":\"HIGH\","
                                + "\"people\":1,\"residentId\":\"RES-999\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String incidentId = read(created).get("id").asText();
        assertNotNull(incidentId);
        JsonNode incidents = read(mockMvc.perform(get("/api/state").secure(true)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn()).get("incidents");
        assertTrue(iterable(incidents).stream().anyMatch(incident ->
                incidentId.equals(incident.get("id").asText())
                        && "RES-001".equals(incident.get("residentId").asText())));

        mockMvc.perform(post("/api/auth/logout").secure(true)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me").secure(true).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login").secure(true)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return read(result).get("token").asText();
    }

    private JsonNode read(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static java.util.List<JsonNode> iterable(JsonNode array) {
        java.util.List<JsonNode> values = new java.util.ArrayList<>();
        array.forEach(values::add);
        return values;
    }
}
