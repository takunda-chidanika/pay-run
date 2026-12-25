package com.payrun.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A provider that does exactly what a test scripts, call by call. Unscripted calls pay. */
public class FakeProvider implements AutoCloseable {

    public enum Reply { PAY, DECLINE, BUSY, ERROR, PAY_THEN_HANG, HANG, PAY_WHEN_RELEASED }

    private static final Pattern BODY =
            Pattern.compile("\"recipient\":\"(\\d+)\".*\"amount\":([0-9.]+)");

    private final HttpServer server;
    private final ExecutorService executor =
            Executors.newCachedThreadPool(Thread.ofPlatform().name("fake-provider-", 0).daemon().factory());
    private final Map<String, Deque<Reply>> scripts = new ConcurrentHashMap<>();
    private final Map<String, List<String>> keysByRecipient = new ConcurrentHashMap<>();
    private final Map<String, BigDecimal> paidByKey = new ConcurrentHashMap<>();
    private final CountDownLatch closed = new CountDownLatch(1);

    private final Map<String, Gate> gates = new ConcurrentHashMap<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();

    /** Holds calls at the provider until a test releases them. */
    public record Gate(CountDownLatch arrived, CountDownLatch released) {
    }

    public FakeProvider() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(executor);
        server.createContext("/payments", this::handle);
        server.start();
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public void script(String recipient, Reply... replies) {
        scripts.put(recipient, new ArrayDeque<>(Arrays.asList(replies)));
    }

    /** Every call for these recipients waits. "arrived" opens once the given number are waiting. */
    public Gate gate(int arrivals, List<String> recipients) {
        var gate = new Gate(new CountDownLatch(arrivals), new CountDownLatch(1));
        recipients.forEach(recipient -> {
            gates.put(recipient, gate);
            script(recipient, Reply.PAY_WHEN_RELEASED);
        });
        return gate;
    }

    public int maxInFlight() {
        return maxInFlight.get();
    }

    public List<String> keysFor(String recipient) {
        return keysByRecipient.getOrDefault(recipient, List.of());
    }

    public BigDecimal paidTotal() {
        return paidByKey.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void handle(HttpExchange exchange) throws IOException {
        maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
        try {
            answer(exchange);
        } finally {
            inFlight.decrementAndGet();
        }
    }

    private void answer(HttpExchange exchange) throws IOException {
        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
        String body = new String(exchange.getRequestBody().readAllBytes());
        Matcher fields = BODY.matcher(body);
        if (!fields.find()) {
            respond(exchange, 400);
            return;
        }
        String recipient = fields.group(1);
        BigDecimal amount = new BigDecimal(fields.group(2));
        keysByRecipient.computeIfAbsent(recipient, r -> new CopyOnWriteArrayList<>()).add(key);

        Deque<Reply> script = scripts.getOrDefault(recipient, new ArrayDeque<>());
        Reply reply = script.isEmpty() ? Reply.PAY : script.poll();
        try {
            switch (reply) {
                case PAY -> {
                    paidByKey.putIfAbsent(key, amount);
                    respond(exchange, 200);
                }
                case DECLINE -> respond(exchange, 422);
                case BUSY -> respond(exchange, 429);
                case ERROR -> respond(exchange, 500);
                case PAY_THEN_HANG -> {
                    paidByKey.putIfAbsent(key, amount);
                    closed.await();
                }
                case HANG -> closed.await();
                case PAY_WHEN_RELEASED -> {
                    Gate gate = gates.get(recipient);
                    gate.arrived().countDown();
                    gate.released().await();
                    paidByKey.putIfAbsent(key, amount);
                    respond(exchange, 200);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void respond(HttpExchange exchange, int status) throws IOException {
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    @Override
    public void close() {
        closed.countDown();
        gates.values().forEach(gate -> gate.released().countDown());
        server.stop(0);
        executor.shutdownNow();
    }
}
