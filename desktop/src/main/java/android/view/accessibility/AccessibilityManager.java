package android.view.accessibility;

/** Um leitor de ecrã a ler a app: no Windows não se sabe pela app. */
public final class AccessibilityManager {
    public boolean isEnabled() {
        return false;
    }

    public boolean isTouchExplorationEnabled() {
        return false;
    }
}
