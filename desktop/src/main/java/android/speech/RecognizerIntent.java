package android.speech;

/** Os nomes do reconhecimento de voz do Android; no Windows não há (ver Intent.resolveActivity). */
public final class RecognizerIntent {
    private RecognizerIntent() {}

    public static final String ACTION_RECOGNIZE_SPEECH = "android.speech.action.RECOGNIZE_SPEECH";
    public static final String EXTRA_LANGUAGE_MODEL = "android.speech.extra.LANGUAGE_MODEL";
    public static final String EXTRA_PROMPT = "android.speech.extra.PROMPT";
    public static final String EXTRA_RESULTS = "android.speech.extra.RESULTS";
    public static final String LANGUAGE_MODEL_FREE_FORM = "free_form";
}
