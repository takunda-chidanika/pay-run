package com.payrun.api.labs;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("labs")
public class LabController {

    private final Map<String, Lab> labs;
    private final Semaphore oneAtATime = new Semaphore(1);

    public LabController(List<Lab> labs) {
        this.labs = labs.stream().collect(Collectors.toMap(Lab::name, Function.identity()));
    }

    @PostMapping("/api/labs/{name}/{variant}")
    public Map<String, Object> run(@PathVariable String name, @PathVariable String variant)
            throws InterruptedException {
        Lab lab = labs.get(name);
        if (lab == null || !List.of("broken", "fixed").contains(variant)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Labs: " + labs.keySet() + ", broken or fixed");
        }
        if (!oneAtATime.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Another lab is running");
        }
        try {
            return variant.equals("broken") ? lab.broken() : lab.fixed();
        } catch (UnsupportedOperationException e) {
            throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, e.getMessage());
        } finally {
            oneAtATime.release();
        }
    }
}
