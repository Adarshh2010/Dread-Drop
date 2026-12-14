package app.watercheck;

import android.content.Context;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class AlarmSound {
    private static final long MUSIC_DELAY_AFTER_VOICE_MS = 1_200;
    private static final long MUSIC_PHASE_MS = 3_000;
    private static final long SAFETY_SPEECH_MS = 16_000;
    private static final int MUSIC_BOOST_MB = 2000;
    private static final int CREEPY_BOOST_MB = 2200;
    private static final int SFX_BOOST_MB = 1800;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private final AudioFocusRequest focusRequest;
    private final MediaPlayer player;
    private final MediaPlayer creepyPlayer;
    private final MediaPlayer[] sfxPlayers;
    private final List<LoudnessEnhancer> musicEnhancers = new ArrayList<>();
    private final List<LoudnessEnhancer> sfxEnhancers = new ArrayList<>();

    private final List<Integer> questionDeck = new ArrayList<>();
    private final List<Integer> commandDeck = new ArrayList<>();
    private final List<Integer> scaryDeck = new ArrayList<>();
    private final List<Integer> sfxDeck = new ArrayList<>();
    private int questionCursor;
    private int commandCursor;
    private int scaryCursor;
    private int sfxCursor;
    private final int firstPromptIndex;
    private final int missedCount;
    private int utteranceSeq;
    private boolean useCreepyTrack;
    private boolean inVoicePhase = true;
    private boolean pendingWhisper;
    private String queuedWhisper = "";

    private final TextToSpeech tts;
    private final Bundle ttsParams = new Bundle();
    private boolean ready;
    private boolean stopped;
    private boolean spoke;

    private final Runnable startMusicBurst = this::enterScaryMusicPhase;
    private final Runnable midBreakSwitch = this::switchToCreepyPhase;
    private final Runnable nextCycle = this::repeatVoice;
    private final Runnable speechTimeout = () -> onVoiceTimeout(utteranceSeq);

    AlarmSound(Context context, int initialPromptIndex, int missedCount) {
        this.firstPromptIndex = Math.max(0, initialPromptIndex) % WaterPlan.PROMPTS.length;
        this.missedCount = Math.max(0, missedCount);
        for (int i = 0; i < WaterPlan.PROMPTS.length; i++) questionDeck.add(i);
        Collections.shuffle(questionDeck);
        for (int i = 0; i < WaterPlan.SPOKEN_COMMANDS.length; i++) commandDeck.add(i);
        Collections.shuffle(commandDeck);
        for (int i = 0; i < WaterPlan.SPOKEN_SCARY.length; i++) scaryDeck.add(i);
        Collections.shuffle(scaryDeck);

        this.audio = context.getSystemService(AudioManager.class);
        this.focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(ReminderReceiver.ALARM_AUDIO)
                .setOnAudioFocusChangeListener(focusChange -> { })
                .build();
        ttsParams.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);

        player = createMusicPlayer(context, R.raw.soundbed, MUSIC_BOOST_MB);
        creepyPlayer = createMusicPlayer(context, R.raw.soundbed_creepy, CREEPY_BOOST_MB);

        sfxPlayers = new MediaPlayer[]{
                createSfxPlayer(context, R.raw.knock),
                createSfxPlayer(context, R.raw.sfx_creak),
                createSfxPlayer(context, R.raw.sfx_bell),
                createSfxPlayer(context, R.raw.sfx_clock),
                createSfxPlayer(context, R.raw.sfx_wind)
        };
        for (int i = 0; i < sfxPlayers.length; i++) sfxDeck.add(i);
        Collections.shuffle(sfxDeck);

        tts = new TextToSpeech(context, result -> handler.post(() -> configureVoice(result)));
    }

    private MediaPlayer createMusicPlayer(Context context, int resId, int boostMb) {
        MediaPlayer mp = MediaPlayer.create(context, resId, ReminderReceiver.ALARM_AUDIO, 0);
        if (mp != null) {
            mp.setLooping(true);
            mp.setVolume(1.0f, 1.0f);
            mp.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setOnErrorListener((m, what, extra) -> {
                if (!stopped) {
                    try { m.reset(); } catch (IllegalStateException ignored) { }
                }
                return true;
            });
            attachBoost(mp, boostMb, musicEnhancers);
        }
        return mp;
    }

    private MediaPlayer createSfxPlayer(Context context, int resId) {
        MediaPlayer mp = MediaPlayer.create(context, resId, ReminderReceiver.ALARM_AUDIO, 0);
        if (mp != null) {
            mp.setVolume(1.0f, 1.0f);
            mp.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK);
            attachBoost(mp, SFX_BOOST_MB, sfxEnhancers);
        }
        return mp;
    }

    private void attachBoost(MediaPlayer mp, int targetMb, List<LoudnessEnhancer> bucket) {
        LoudnessEnhancer boost = null;
        try {
            boost = new LoudnessEnhancer(mp.getAudioSessionId());
            boost.setTargetGain(targetMb);
            boost.setEnabled(true);
            bucket.add(boost);
        } catch (RuntimeException ignored) {
            if (boost != null) {
                try { boost.release(); } catch (RuntimeException ignored2) { }
            }
        }
    }

    void start() {
        if (stopped) return;
        requestFocus();
        inVoicePhase = true;
        pauseAllMusic();
        // Voice speaks first in eerie silence; if TTS isn't ready within 1.8s, fallback triggers scary music
        handler.postDelayed(this::voiceCue, 450);
    }

    void ensurePlaying() {
        if (stopped) return;
        requestFocus();
        if (inVoicePhase) return;
        MediaPlayer active = activeMusic();
        if (active != null) {
            try {
                active.setVolume(1.0f, 1.0f);
                if (!active.isPlaying()) active.start();
            } catch (IllegalStateException ignored) { }
        }
    }

    private MediaPlayer activeMusic() {
        if (useCreepyTrack && creepyPlayer != null) return creepyPlayer;
        return player != null ? player : creepyPlayer;
    }

    private void pauseAllMusic() {
        for (LoudnessEnhancer boost : musicEnhancers) {
            try { boost.setEnabled(false); } catch (RuntimeException ignored) { }
        }
        for (MediaPlayer mp : new MediaPlayer[]{player, creepyPlayer}) {
            if (mp == null) continue;
            try {
                if (mp.isPlaying()) mp.pause();
            } catch (IllegalStateException ignored) { }
        }
    }

    private void playNextSfx() {
        if (stopped || sfxPlayers.length == 0) return;
        stopAllSfx();
        if (sfxCursor >= sfxDeck.size()) {
            Collections.shuffle(sfxDeck);
            sfxCursor = 0;
        }
        MediaPlayer sfx = sfxPlayers[sfxDeck.get(sfxCursor++)];
        if (sfx == null) return;
        try {
            sfx.setVolume(1.0f, 1.0f);
            sfx.seekTo(0);
            sfx.start();
        } catch (IllegalStateException ignored) { }
    }

    private void stopAllSfx() {
        for (MediaPlayer sfx : sfxPlayers) {
            if (sfx == null) continue;
            try {
                if (sfx.isPlaying()) sfx.pause();
            } catch (IllegalStateException ignored) { }
        }
    }

    private void switchMusicTrack(boolean creepy) {
        if (stopped) return;
        useCreepyTrack = creepy;
        for (LoudnessEnhancer boost : musicEnhancers) {
            try { boost.setEnabled(true); } catch (RuntimeException ignored) { }
        }
        MediaPlayer next = activeMusic();
        MediaPlayer prev = creepy ? player : creepyPlayer;
        if (prev != null && prev != next) {
            try {
                if (prev.isPlaying()) prev.pause();
            } catch (IllegalStateException ignored) { }
        }
        if (next != null) {
            try {
                next.setVolume(1.0f, 1.0f);
                if (!next.isPlaying()) next.start();
            } catch (IllegalStateException ignored) { }
        }
    }

    private void requestFocus() {
        if (audio != null) {
            try { audio.requestAudioFocus(focusRequest); } catch (RuntimeException ignored) { }
        }
    }

    private void configureVoice(int result) {
        if (stopped || result != TextToSpeech.SUCCESS) return;
        Set<Voice> voices = tts.getVoices();
        Voice choice = null;
        if (voices != null) {
            for (Voice voice : voices) {
                if (voice.isNetworkConnectionRequired() || !"en".equals(voice.getLocale().getLanguage())) continue;
                if (choice == null || (voice.getQuality() >= Voice.QUALITY_NORMAL && choice.getQuality() < Voice.QUALITY_NORMAL)) {
                    choice = voice;
                } else if (Locale.UK.equals(voice.getLocale()) && voice.getQuality() >= Voice.QUALITY_NORMAL) {
                    choice = voice;
                }
                if (Locale.UK.equals(voice.getLocale()) && voice.getQuality() >= Voice.QUALITY_HIGH) break;
            }
        }
        boolean configured = choice != null && tts.setVoice(choice) == TextToSpeech.SUCCESS;
        if (!configured) {
            int lang = tts.setLanguage(Locale.US);
            if (lang < TextToSpeech.LANG_AVAILABLE) lang = tts.setLanguage(Locale.ENGLISH);
            if (lang < TextToSpeech.LANG_AVAILABLE) return;
        }
        tts.setAudioAttributes(ReminderReceiver.ALARM_AUDIO);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) { }
            @Override public void onDone(String utteranceId) {
                int seq = parseSeq(utteranceId);
                handler.post(() -> onUtteranceFinished(seq));
            }
            @Override public void onError(String utteranceId) {
                int seq = parseSeq(utteranceId);
                handler.post(() -> onUtteranceFinished(seq));
            }
        });
        ready = true;
        if (!spoke && inVoicePhase) speak();
    }

    private static int parseSeq(String utteranceId) {
        if (utteranceId == null || !utteranceId.startsWith("water_")) return -1;
        try {
            return Integer.parseInt(utteranceId.substring(6));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static int nextFromDeck(List<Integer> deck, int cursor) {
        if (cursor >= deck.size()) {
            Collections.shuffle(deck);
            return 0;
        }
        return cursor;
    }

    private void speak() {
        if (stopped) return;
        inVoicePhase = true;
        pauseAllMusic();
        stopAllSfx();
        if (!ready) {
            handler.removeCallbacks(startMusicBurst);
            handler.postDelayed(startMusicBurst, 1_500);
            return;
        }
        String question;
        if (!spoke) {
            question = WaterPlan.PROMPTS[firstPromptIndex];
        } else {
            questionCursor = nextFromDeck(questionDeck, questionCursor);
            question = WaterPlan.PROMPTS[questionDeck.get(questionCursor++)];
        }
        spoke = true;
        commandCursor = nextFromDeck(commandDeck, commandCursor);
        String command = WaterPlan.SPOKEN_COMMANDS[commandDeck.get(commandCursor++)];
        scaryCursor = nextFromDeck(scaryDeck, scaryCursor);
        queuedWhisper = WaterPlan.SPOKEN_SCARY[scaryDeck.get(scaryCursor++)];

        String partA = question + " ... " + command;
        if (missedCount > 0) {
            partA += " ... You already missed " + missedCount + (missedCount == 1 ? " glass today." : " glasses today.");
        }
        pendingWhisper = true;
        utteranceSeq++;
        String uid = "water_" + utteranceSeq;

        handler.removeCallbacks(speechTimeout);
        handler.removeCallbacks(startMusicBurst);
        handler.removeCallbacks(midBreakSwitch);
        handler.removeCallbacks(nextCycle);
        tts.setPitch(.78f);
        tts.setSpeechRate(.90f);
        tts.speak(partA, TextToSpeech.QUEUE_FLUSH, ttsParams, uid);
        handler.postDelayed(speechTimeout, SAFETY_SPEECH_MS);
    }

    private void onUtteranceFinished(int seq) {
        if (stopped || (seq >= 0 && seq != utteranceSeq)) return;
        handler.removeCallbacks(speechTimeout);
        if (pendingWhisper) {
            pendingWhisper = false;
            handler.postDelayed(() -> {
                if (stopped) return;
                utteranceSeq++;
                String uid = "water_" + utteranceSeq;
                tts.setPitch(.66f);
                tts.setSpeechRate(.80f);
                tts.speak(queuedWhisper, TextToSpeech.QUEUE_FLUSH, ttsParams, uid);
                handler.postDelayed(speechTimeout, SAFETY_SPEECH_MS);
            }, 650);
            return;
        }
        handler.removeCallbacks(startMusicBurst);
        handler.postDelayed(startMusicBurst, MUSIC_DELAY_AFTER_VOICE_MS);
    }

    private void onVoiceTimeout(int seq) {
        if (stopped || (seq >= 0 && seq != utteranceSeq)) return;
        pendingWhisper = false;
        enterScaryMusicPhase();
    }

    private void enterScaryMusicPhase() {
        if (stopped) return;
        inVoicePhase = false;
        switchMusicTrack(false);
        handler.removeCallbacks(midBreakSwitch);
        handler.removeCallbacks(nextCycle);
        handler.postDelayed(midBreakSwitch, MUSIC_PHASE_MS);
    }

    private void switchToCreepyPhase() {
        if (stopped) return;
        inVoicePhase = false;
        playNextSfx();
        switchMusicTrack(true);
        handler.removeCallbacks(nextCycle);
        handler.postDelayed(nextCycle, MUSIC_PHASE_MS);
    }

    private void voiceCue() {
        if (stopped) return;
        if (!spoke) speak();
    }

    private void repeatVoice() {
        if (stopped) return;
        inVoicePhase = true;
        pauseAllMusic();
        stopAllSfx();
        handler.postDelayed(this::speak, 550);
    }

    void stop() {
        if (stopped) return;
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        tts.stop();
        tts.shutdown();
        for (LoudnessEnhancer boost : musicEnhancers) {
            try { boost.release(); } catch (RuntimeException ignored) { }
        }
        musicEnhancers.clear();
        for (LoudnessEnhancer boost : sfxEnhancers) {
            try { boost.release(); } catch (RuntimeException ignored) { }
        }
        sfxEnhancers.clear();
        for (MediaPlayer sfx : sfxPlayers) {
            if (sfx != null) sfx.release();
        }
        if (creepyPlayer != null) creepyPlayer.release();
        if (player != null) player.release();
        if (audio != null) {
            try { audio.abandonAudioFocusRequest(focusRequest); } catch (RuntimeException ignored) { }
        }
    }
}
