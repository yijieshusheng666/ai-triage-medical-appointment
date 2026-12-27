package com.aitriage.job;

import com.aitriage.domain.Appointment;
import com.aitriage.domain.AppointmentStatus;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Component
@ConditionalOnProperty(name = "aitriage.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class AppointmentReminderJob {

    private static final Logger log = LoggerFactory.getLogger(AppointmentReminderJob.class);

    private final AppointmentRepository appointmentRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    public AppointmentReminderJob(AppointmentRepository appointmentRepository,
                                  NotificationService notificationService,
                                  Clock clock) {
        this.appointmentRepository = appointmentRepository;
        this.notificationService = notificationService;
        this.clock = clock;
    }

    /**
     * 每日 08:00 执行：对明日就诊与当日就诊的已预约患者各提醒一次。
     */
    @Scheduled(zone = "Asia/Shanghai", cron = "0 0 8 * * *")
    public void remind() {
        LocalDate today = LocalDate.now(clock);
        remindFor(today, "当天就诊提醒");
        remindFor(today.plusDays(1), "次日就诊提醒");
    }

    private void remindFor(LocalDate date, String label) {
        List<Appointment> appointments = appointmentRepository.findByVisitDate(date).stream()
                .filter(appointment -> appointment.getStatus() == AppointmentStatus.BOOKED)
                .toList();
        for (Appointment appointment : appointments) {
            notificationService.notifyAppointment(appointment.getId(), "APPOINTMENT_REMINDER",
                    label + "：" + date + "，请按时到院并完成签到。");
        }
        log.info("{}完成，日期={}，数量={}", label, date, appointments.size());
    }
}
