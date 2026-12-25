package com.payrun.api.batch;

import com.payrun.api.batch.BatchRepository.BatchView;
import com.payrun.api.feeder.BatchRunner;
import com.payrun.api.intake.CsvIntake;
import com.payrun.api.ledger.Reconciliation;
import com.payrun.api.ledger.ReconciliationService;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/batches")
public class BatchController {

    private final CsvIntake intake;
    private final BatchRunner runner;
    private final BatchRepository batches;
    private final ReconciliationService reconciliation;

    public BatchController(CsvIntake intake, BatchRunner runner, BatchRepository batches,
                           ReconciliationService reconciliation) {
        this.intake = intake;
        this.runner = runner;
        this.batches = batches;
        this.reconciliation = reconciliation;
    }

    @PostMapping
    public ResponseEntity<Map<String, Long>> upload(@RequestParam(defaultValue = "sequential") String engine,
                                                    @RequestParam MultipartFile file) throws IOException {
        if (!runner.hasEngine(engine)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown engine: " + engine);
        }
        long id = intake.receive(file.getInputStream(), engine);
        return ResponseEntity.accepted().location(URI.create("/api/batches/" + id)).body(Map.of("batchId", id));
    }

    @GetMapping("/{id}")
    public BatchView get(@PathVariable long id) {
        return batches.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No batch " + id));
    }

    @GetMapping("/{id}/reconciliation")
    public Reconciliation reconcile(@PathVariable long id) {
        return reconciliation.reconcile(id, get(id).accountId());
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable long id) {
        get(id);
        if (!runner.cancel(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Batch " + id + " is not queued or running");
        }
        return ResponseEntity.accepted().build();
    }
}
