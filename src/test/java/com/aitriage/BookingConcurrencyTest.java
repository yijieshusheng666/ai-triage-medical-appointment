package com.aitriage;

import com.aitriage.domain.*;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.ScheduleRepository;
import com.aitriage.repository.VisitorRepository;
import com.aitriage.security.AuthContext;
import com.aitriage.security.AuthContextHolder;
import com.aitriage.service.AppointmentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aitriage_concurrency;MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=DATE,VALUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "aitriage.rules-dir=target/test-rules-concurrency"
})
@ActiveProfiles("test")
@Import(TestClockConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BookingConcurrencyTest {

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private ScheduleRepository scheduleRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private VisitorRepository visitorRepository;

    @Autowired
    private MutableClock clock;

    @Test
    void simultaneousCheckinsHaveDistinctQueueNumbers() throws Exception {
        clock.set(LocalDateTime.of(2026, 12, 5, 9, 0));
        Schedule slot = scheduleRepository.findByDateOrderByPeriodAsc(LocalDate.now(clock)).get(0);
        List<Long> appointments = new ArrayList<>();
        AuthContextHolder.set(new AuthContext(1L, Role.PATIENT));
        try {
            for (Visitor visitor : visitorRepository.findByPatientIdOrderByIdAsc(1L)) {
                appointments.add(appointmentService.book(new AppointmentService.BookCommand(
                        visitor.getId(), slot.getId(), null, null, "queue-" + visitor.getId())).id());
            }
        } finally {
            AuthContextHolder.clear();
        }
        var pool = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var futures = appointments.stream().map(id -> pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                AuthContextHolder.set(new AuthContext(1L, Role.PATIENT));
                try {
                    return appointmentService.checkin(id, "ONLINE").queueNo();
                } finally {
                    AuthContextHolder.clear();
                }
            })).toList();
            List<Integer> numbers = new ArrayList<>();
            for (var future : futures) numbers.add(future.get(10, TimeUnit.SECONDS));
            assertEquals(List.of(1, 2), numbers.stream().sorted().toList());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void ac09ConcurrentBookingOnlyOneSucceeds() throws Exception {
        clock.set(LocalDateTime.of(2026, 12, 5, 9, 0));
        Visitor visitor = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0);
        Schedule schedule = new Schedule();
        schedule.setDoctorId(1L);
        schedule.setDate(LocalDate.now(clock).plusDays(1));
        schedule.setPeriod(Period.AM);
        schedule.setQuota(1);
        schedule.setBooked(0);
        schedule.setStatus(ScheduleStatus.OPEN);
        schedule.setRegType(RegType.NORMAL);
        schedule.setLocation("门诊楼3层A区");
        schedule = scheduleRepository.saveAndFlush(schedule);
        Long scheduleId = schedule.getId();
        Long patientId = visitor.getPatientId();

        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int index = i;
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                AuthContextHolder.set(new AuthContext(patientId, Role.PATIENT));
                try {
                    appointmentService.book(new AppointmentService.BookCommand(
                            visitor.getId(), scheduleId, null, null, "concurrency-" + index));
                    return true;
                } catch (Exception ex) {
                    return false;
                } finally {
                    AuthContextHolder.clear();
                }
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        int success = 0;
        for (Future<Boolean> future : futures) {
            if (future.get(20, TimeUnit.SECONDS)) {
                success++;
            }
        }
        executor.shutdown();

        assertEquals(1, success, "同一号源并发提交仅应有一单成功");
        assertEquals(1, scheduleRepository.findById(scheduleId).orElseThrow().getBooked());
        assertEquals(1, appointmentRepository.findByScheduleIdAndStatus(scheduleId, AppointmentStatus.BOOKED).size());
    }
}
