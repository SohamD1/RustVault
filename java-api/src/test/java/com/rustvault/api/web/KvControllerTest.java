package com.rustvault.api.web;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rustvault.api.service.GetResult;
import com.rustvault.api.service.KvClusterService;
import com.rustvault.api.service.WriteResult;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(KvController.class)
class KvControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private KvClusterService clusterService;

    @Test
    void putReturnsReplicaMetadata() throws Exception {
        when(clusterService.put(eq("user:123"), eq("value")))
            .thenReturn(new WriteResult("user:123", List.of("node-a", "node-b"), 42));

        mockMvc.perform(put("/kv/user:123")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"value\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.key").value("user:123"))
            .andExpect(jsonPath("$.replicaNodes[0]").value("node-a"));
    }

    @Test
    void getReturnsStoredValue() throws Exception {
        when(clusterService.get("user:123"))
            .thenReturn(new GetResult("user:123", "value", "node-b", 99));

        mockMvc.perform(get("/kv/user:123"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value").value("value"))
            .andExpect(jsonPath("$.nodeId").value("node-b"));
    }
}

