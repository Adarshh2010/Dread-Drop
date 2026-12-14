package app.watercheck;

import java.time.Instant;
import java.time.ZoneId;

public final class WaterPlanCheck {
    static long time(String value) { return Instant.parse("2026-12-" + value + ":00Z").toEpochMilli(); }

    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    public static void main(String[] args) {
        ZoneId zone = ZoneId.of("UTC");
        long initial = time("13T08:00");
        WaterPlan plan = new WaterPlan(initial, zone);
        check(plan.goal * WaterPlan.GLASS_ML == 3000, "ten 300 mL glasses");
        check(plan.due == time("13T11:00"), "first alarm at 11");
        check(plan.plannedBy(time("13T16:00"), zone) == 5, "whole-glass pacing estimate");
        check(plan.logEarlier(450, time("13T19:59"), zone), "save typed mL");
        check(plan.consumedMl == 450 && plan.glasses() == 1 && plan.remainingMl() == 2550, "exact mL and whole glasses");
        check(plan.due >= time("13T20:44"), "space late intake without catchup");
        check(WaterPlan.historySlot(plan.day) == WaterPlan.historySlot(plan.day - 30), "bounded history");
        check(!WaterPlan.dailyNote(plan.day).equals(WaterPlan.dailyNote(plan.day + 1)), "rotating check-ins");
        check(plan.setWindow(13 * 60, 19 * 60, initial, zone) && plan.due == time("13T13:00"), "editable school hours");
        check(!plan.setWindow(19 * 60, 13 * 60, initial, zone), "reject reversed hours");

        plan = new WaterPlan(initial, zone);
        plan.smart = false;
        for (String answer : new String[]{"Yes", " no", "no ", "YES", "y", ""}) {
            check(WaterPlan.parse(answer) == null, "exact lowercase");
        }
        check(!plan.ring(initial, zone), "no alarm before the window");
        long first = time("13T11:00");
        check(plan.ring(first, zone), "ring when due");
        String firstQuote = WaterPlan.alarmQuote(plan.quoteIndex);
        check(plan.alarmId == first && plan.nextEvent(time("13T11:30"), zone) == 0, "no timeout");
        check(!plan.logEarlier(600, time("13T11:30"), zone), "manual log cannot bypass the alarm");
        check(!plan.setWindow(720, 1200, first, zone), "window cannot change during the alarm");
        plan.changeGoal(1);
        check(plan.goal == 10, "goal cannot change during the alarm");
        check(!plan.startPreview(time("13T11:30")), "test cannot replace active alarm");
        check(!plan.resolve(first + 1, WaterPlan.Answer.YES, time("13T12:30"), zone), "reject stale tokens");
        check(plan.resolve(first, WaterPlan.parse("no"), time("13T12:30"), zone), "accept no after 90 minutes");
        check(plan.missed == 1 && plan.consumedMl == 0, "miss does not log intake");
        check(plan.due == time("13T12:45"), "retry interval");
        check(!plan.resolve(first, WaterPlan.Answer.NO, time("13T12:30"), zone), "resolve once");
        check(plan.ring(time("13T12:45"), zone) && plan.prompt == 1, "rotate prompts");
        check(!firstQuote.equals(WaterPlan.alarmQuote(plan.quoteIndex)), "rotate motivational quotes");
        check(plan.resolve(plan.alarmId, WaterPlan.parse("yes"), time("13T12:46"), zone), "accept yes");
        check(plan.consumedMl == 300 && plan.missed == 0, "log and clear a missed glass");

        long beforeTest = plan.due;
        check(plan.startPreview(time("13T13:00")) && plan.preview, "preview has a persistent alarm token");
        int previousQuote = plan.quoteIndex;
        check(plan.resolve(plan.alarmId, WaterPlan.Answer.YES, time("13T13:04"), zone), "preview accepts typed answer");
        check(plan.consumedMl == 300 && plan.due == beforeTest, "preview leaves intake and schedule unchanged");
        check(plan.startPreview(time("13T13:05")) && plan.quoteIndex != previousQuote, "consecutive previews get different quotes");
        check(plan.resolve(plan.alarmId, WaterPlan.Answer.NO, time("13T13:06"), zone), "test no exits");
        check(plan.consumedMl == 300 && plan.missed == 0, "test no keeps totals");
        plan.due = time("13T21:00");
        check(!plan.ring(plan.due, zone), "no new alarm at 9 PM");
        check(plan.nextEvent(time("13T21:00"), zone) == time("14T11:00"), "next day at 11");
        plan.due = time("13T20:45");
        check(plan.ring(plan.due, zone), "ring before the window closes");
        long token = plan.alarmId;
        plan.rollDay(time("14T01:00"), zone);
        check(plan.alarmId == token && plan.consumedMl == 0, "daily reset preserves the active alarm");
        check(plan.resolve(token, WaterPlan.Answer.YES, time("14T01:00"), zone), "answer across midnight");
        plan.changeGoal(1);
        check(plan.complete() && plan.nextEvent(time("14T12:00"), zone) == time("15T11:00"), "quiet after completing a goal");
        plan.paused = true;
        check(plan.nextEvent(time("14T12:00"), zone) == 0, "pause cancels future alarms");
        System.out.println("Passed alarm answer, bypass, preview, mL, schedule, and day-reset checks.");
    }
}
