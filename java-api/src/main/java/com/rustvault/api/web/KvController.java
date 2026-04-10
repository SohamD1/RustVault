package com.rustvault.api.web;

import com.rustvault.api.service.KvClusterService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/kv")
@Validated
public class KvController {
    private final KvClusterService clusterService;

    public KvController(KvClusterService clusterService) {
        this.clusterService = clusterService;
    }

    @PutMapping("/{key}")
    public ResponseEntity<PutValueResponse> put(
        @PathVariable @NotBlank String key,
        @Valid @RequestBody PutValueRequest request
    ) {
        var result = clusterService.put(key, request.getValue());
        return ResponseEntity.ok(new PutValueResponse(result.key(), result.replicaNodes(), result.timestamp()));
    }

    @GetMapping("/{key}")
    public ResponseEntity<GetValueResponse> get(@PathVariable @NotBlank String key) {
        var result = clusterService.get(key);
        return ResponseEntity.ok(new GetValueResponse(result.key(), result.value(), result.nodeId(), result.timestamp()));
    }

    @DeleteMapping("/{key}")
    public ResponseEntity<Void> delete(@PathVariable @NotBlank String key) {
        clusterService.delete(key);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<List<ScanEntryResponse>> scan(
        @RequestParam @NotBlank String prefix,
        @RequestParam(defaultValue = "100") @Min(1) @Max(10000) Integer limit
    ) {
        List<ScanEntryResponse> response = clusterService.scan(prefix, limit).stream()
            .map(result -> new ScanEntryResponse(result.key(), result.value(), result.nodeId(), result.timestamp()))
            .toList();
        return ResponseEntity.ok(response);
    }
}

