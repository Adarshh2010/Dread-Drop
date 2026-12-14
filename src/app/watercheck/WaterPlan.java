package app.watercheck;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

final class WaterPlan {
    static final int GLASS_ML = 300;
    static final int DEFAULT_GOAL = 10;
    static final long MINUTE = 60_000;
    static final int HISTORY_DAYS = 30;
    static final String[] FEELINGS = {"Good", "Okay", "Tired"};
    private static final String[] DAILY_NOTES = {
        "Thirst · Keep a glass nearby and see if you feel less thirsty by afternoon.",
        "Focus · Dehydration can make it harder to think clearly. How did your study session feel today?",
        "Cooling down · Water helps your body regulate temperature. Check in after a walk or workout.",
        "Dry mouth · Notice how your mouth feels during a busy morning.",
        "Your routine · Which cue helped most today? Try linking a glass to a meal tomorrow.",
        "Energy · How did you feel this afternoon? Use your check-ins to spot patterns over time.",
        "Small wins · A day with a few logged glasses still shows you what’s working.",
        "School days · When did you remember to take a sip today? That moment can become your cue.",
        "Your environment · Did keeping the bottle in sight change anything today?",
        "First step · Think of one time you followed through today. Make that moment easy to repeat.",
        "Busy afternoons · Notice the time you usually reach for water. What was happening right before?",
        "A fresh start · Pick one easy time to drink water tomorrow, like when you get home.",
        "After activity · How thirsty did you feel after moving around today?",
        "Consistency · Think about one choice you made for yourself today, even if the day got busy."
    };
    static final int DEFAULT_START = 11 * 60;
    static final int DEFAULT_END = 21 * 60;
    static final String[] PROMPTS = {
        "Did you drink your water?",
        "Did you finish the whole glass?",
        "One glass. Did you drink it?",
        "Did you drink the water you poured?",
        "Did you drink the last glass?",
        "Did you actually drink your water yet?",
        "The glass is waiting. Did you drink your water?",
        "Still waiting in the dark. Did you drink your water?",
        "Do not ignore the knock. Did you drink your water?",
        "Answer honestly. Did you drink your water?",
        "One full glass. Did you drink your water now?",
        "Time keeps ticking. Did you drink your water?"
    };
    static final String[] SPOKEN_COMMANDS = {
        "Drink your water.",
        "Drink a full glass right now.",
        "Pick up your glass and drink every drop.",
        "Pour cold water and finish the whole glass.",
        "Do not put it off. Drink your water now.",
        "Take a full 300 milliliter glass right now.",
        "Go drink your water before the next sound.",
        "Finish one whole glass right now.",
        "Stop scrolling and drink your water.",
        "Stand up, drink your water, and come back.",
        "Walk to your bottle and take a real drink right now.",
        "Do not lie to yourself. Go drink a full glass.",
        "One glass of water right now, before I knock again.",
        "Fill your cup, drink it all, and answer honestly.",
        "Stop delaying. Drink your water right this second.",
        "Your body is waiting. Go finish one full glass now.",
        "Do not leave this glass untouched. Drink it now.",
        "Take your water right now and prove you finished it."
    };
    static final String[] SPOKEN_SCARY = {
        "Wait... did you hear that behind the door... never mind. Don't look back.",
        "Hold on... someone else was just standing there... no, wait... just drink it.",
        "Listen... why did the hallway go quiet all of a sudden...",
        "Wait a second... wasn't that glass already moved... or did something...",
        "Shh... don't move... something just shifted near the door...",
        "Did you lock the door before you sat down... wait... don't check yet. Just drink.",
        "There's a shadow right at the edge of the room... wait... it's still there...",
        "Stop... why does the air feel colder right behind your neck...",
        "Wait... I thought I heard footsteps stop outside... don't turn around...",
        "Something is watching from the dark... waiting to see if you actually...",
        "Do you feel like someone is standing right behind your chair... or is it just...",
        "Wait... the door handle moved a little... didn't it...",
        "Listen closely... that wasn't the house settling... that was...",
        "Why is the room so still all of a sudden... as if something is holding its breath...",
        "Don't look at the doorway right now... just pick up the glass...",
        "Wait... you didn't leave the hall light off, did you...",
        "Something just tapped the glass... wait... no, that came from the window...",
        "Did you hear that breathing... no, stop listening... just finish your water...",
        "Wait... why did the shadow by the wall just get taller...",
        "Someone is still awake in the dark with you... watching if you'll...",
        "Shh... wait... was that a knock... or did something scratch the...",
        "Look straight at the screen... don't check behind you... not yet...",
        "Wait... the silence right before the next knock... you feel that too, right...",
        "Something is waiting for you to ignore this... so don't...",
        "Hold on... did the floorboard behind you just creak... stay still...",
        "Wait... why does it sound like somebody is humming in the next room...",
        "Don't look in the mirror on your way to the kitchen... just...",
        "Wait... there were two knocks, weren't there... why was the second one closer...",
        "Something knows you haven't drunk it yet... it's getting...",
        "Shh... listen... it's right outside now...",
        "Wait... why did the curtain move when the window is shut...",
        "Someone is counting how many times you ignore this... don't give them another...",
        "Stop... did you just see something pass behind the reflection on your screen...",
        "Wait... the dark under your bed feels quieter than usual... doesn't it...",
        "Listen... if you don't drink now, the next knock won't wait...",
        "Keep your eyes on the screen... whatever is in the corner isn't..."
    };
    static final String[] NO_FAREWELLS = {
        "You said no... Fine. Pretend nothing is behind you right now.",
        "Interesting choice... Did you hear that soft click by your door?",
        "Okay... Check the dark corner before you put the phone down.",
        "You answered no... Someone in the hallway definitely heard that.",
        "Go ahead and relax... That shadow is still watching you.",
        "No logged... Funny how quiet your room just got.",
        "You think that ended it... Wait until you turn around.",
        "Fine... Keep using your phone. Something is waiting anyway.",
        "You chose no... Don't blame me when the next knock is louder.",
        "Almost gone... Did that reflection on your screen just move?"
    };
    private static final String[] QUOTES = {
        "The knock will come again. Keep one small promise to yourself.",
        "Even in the dark, small habits keep you going.",
        "The shadows can wait. Take care of yourself now.",
        "A small promise kept is stronger than a loud alarm.",
        "What you do a little at a time still adds up.",
        "The shadows are loud. Your next step can be simple.",
        "You’ve made it through harder things than taking a moment for yourself.",
        "A missed glass belongs to the past. You get to choose what happens next.",
        "The room is still. Take a moment to look after yourself.",
        "A busy day can swallow a habit. Give yours a place to land.",
        "One honest answer gives you a better place to start.",
        "You can begin again in the middle of a day.",
        "Quiet effort counts, even when nobody else sees it.",
        "Your future self will remember the little things you kept doing.",
        "The darkness likes ‘later.’ Pick a moment you can actually keep.",
        "Don’t rush to make up the day. Make the next step an easy one.",
        "You made time for plenty today. Save a moment for yourself.",
        "Showing up on an ordinary day is how a habit sticks.",
        "A rough morning can still have a steady afternoon.",
        "Keep the water within reach. Give yourself fewer things to remember.",
        "Let yesterday rest. Give today one small win.",
        "You don’t have to feel ready to do one good thing for yourself.",
        "The knock is loud. The progress is quiet. Both can be real.",
        "Count what you did, and give yourself credit for it."
    };

    static String alarmQuote(int index) {
        return QUOTES[Math.max(0, index) % QUOTES.length];
    }

    private void advanceQuote() {
        quoteIndex = (quoteIndex + 1) % QUOTES.length;
    }

    enum Answer { YES, NO }

    int goal = DEFAULT_GOAL;
    int interval = 60;
    int consumedMl = 0;
    int missed = 0;
    int prompt = -1;
    int quoteIndex = -1;
    long day;
    long due;
    long alarmId;
    boolean paused;
    int startMinute = DEFAULT_START;
    int endMinute = DEFAULT_END;
    boolean preview;
    boolean smart = true;
    int feeling = -1;

    WaterPlan(long now, ZoneId zone) {
        day = local(now, zone).toLocalDate().toEpochDay();
        scheduleRegular(now, zone);
    }

    static Answer parse(String typed) {
        if ("yes".equals(typed)) return Answer.YES;
        if ("no".equals(typed)) return Answer.NO;
        return null;
    }

    int glasses() { return consumedMl / GLASS_ML; }

    int remainingMl() { return Math.max(0, goal * GLASS_ML - consumedMl); }

    int remaining() { return (remainingMl() + GLASS_ML - 1) / GLASS_ML; }

    void rollDay(long now, ZoneId zone) {
        long today = local(now, zone).toLocalDate().toEpochDay();
        if (today == day) return;
        day = today;
        consumedMl = 0;
        missed = 0;
        feeling = -1;
    }

    boolean ring(long now, ZoneId zone) {
        if (paused || alarmId > 0 || remaining() == 0 || now < due || inWindow(now, zone) > now) {
            return false;
        }
        alarmId = now;
        prompt = (prompt + 1) % PROMPTS.length;
        advanceQuote();
        return true;
    }

    boolean startPreview(long now) {
        if (alarmId != 0) return false;
        alarmId = now;
        preview = true;
        advanceQuote();
        return true;
    }

    boolean logEarlier(int amount, long now, ZoneId zone) {
        if (alarmId != 0 || amount <= 0 || amount > Integer.MAX_VALUE - consumedMl) return false;
        addWater(amount);
        scheduleRegular(now, zone);
        return true;
    }

    private void addWater(int amount) {
        int before = glasses();
        consumedMl += amount;
        missed = Math.max(0, missed - (glasses() - before));
    }

    boolean resolve(long token, Answer answer, long now, ZoneId zone) {
        if (alarmId == 0 || token != alarmId || answer == null) return false;
        alarmId = 0;
        if (preview) {
            preview = false;
            return true;
        }
        switch (answer) {
            case YES:
                addWater(GLASS_ML);
                scheduleRegular(now, zone);
                break;
            case NO:
                missed = Math.min(remaining(), missed + 1);
                due = now + Math.min(15, interval) * MINUTE;
                break;
        }
        return true;
    }

    void changeGoal(int newGoal) {
        if (alarmId != 0) return;
        goal = Math.max(1, Math.min(20, newGoal));
        missed = Math.min(missed, remaining());
    }

    static int historySlot(long day) {
        return (int) Math.floorMod(day, (long) HISTORY_DAYS);
    }

    static String dailyNote(long day) {
        return DAILY_NOTES[(int) Math.floorMod(day, (long) DAILY_NOTES.length)];
    }

    boolean complete() { return remaining() == 0; }

    boolean setWindow(int start, int end, long now, ZoneId zone) {
        if (alarmId != 0 || start < 0 || end > 1439 || start >= end) return false;
        startMinute = start;
        endMinute = end;
        scheduleRegular(now, zone);
        return true;
    }

    int plannedBy(long now, ZoneId zone) {
        ZonedDateTime current = local(now, zone);
        int elapsed = current.getHour() * 60 + current.getMinute() - startMinute;
        return Math.min(goal, Math.max(0, elapsed) * goal / (endMinute - startMinute));
    }

    void scheduleRegular(long now, ZoneId zone) {
        long window = inWindow(now, zone);
        if (window > now) {
            due = window;
            return;
        }
        long closing = local(now, zone).toLocalDate().atTime(clockTime(endMinute))
                .atZone(zone).toInstant().toEpochMilli();
        long available = Math.max(0, (closing - now) / MINUTE);
        long spacing = smart ? Math.max(45, Math.min(150, available / (remaining() + 1))) : interval;
        due = inWindow(now + spacing * MINUTE, zone);
    }

    long nextEvent(long now, ZoneId zone) {
        if (paused) return 0;
        if (alarmId > 0) return 0;
        long next = Math.max(now, due);
        if (remaining() == 0) {
            ZonedDateTime tomorrow = local(now, zone).toLocalDate().plusDays(1).atStartOfDay(zone);
            next = Math.max(next, tomorrow.toInstant().toEpochMilli());
        }
        return inWindow(next, zone);
    }

    static LocalTime clockTime(int minute) { return LocalTime.of(minute / 60, minute % 60); }

    private long inWindow(long time, ZoneId zone) {
        ZonedDateTime date = local(time, zone);
        LocalTime clock = date.toLocalTime();
        LocalTime opening = clockTime(startMinute);
        if (clock.isBefore(opening)) {
            return date.toLocalDate().atTime(opening).atZone(zone).toInstant().toEpochMilli();
        }
        if (!clock.isBefore(clockTime(endMinute))) {
            return date.toLocalDate().plusDays(1).atTime(opening).atZone(zone).toInstant().toEpochMilli();
        }
        return time;
    }

    private static ZonedDateTime local(long millis, ZoneId zone) {
        return Instant.ofEpochMilli(millis).atZone(zone);
    }
}
