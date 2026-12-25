package com.payrun.api.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.payrun.api.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class BatchApiTest extends IntegrationTest {

    @Test
    void aMalformedFileSavesNothingAndNamesTheLines() {
        ResponseEntity<String> response = post("""
                recipient,amount
                263774000001,10.00
                263774000002,1e5
                263774000003
                263774000004,10.001
                263774000005,0.00
                """, "sequential");

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("Line 3", "Line 4", "Line 5", "Line 6").doesNotContain("Line 2");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment", Integer.class)).isZero();
    }

    @Test
    void rejectsUnknownEnginesAndBatches() {
        assertThat(post("recipient,amount\n263774000001,10.00\n", "warp").getStatusCode().value()).isEqualTo(400);
        assertThat(api.get().uri("/api/batches/999999").retrieve().toBodilessEntity().getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void labsDoNotExistWithoutTheirProfile() {
        assertThat(api.post().uri("/api/labs/race/broken").retrieve().toBodilessEntity().getStatusCode().value())
                .isEqualTo(404);
    }
}
