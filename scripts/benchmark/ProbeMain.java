/** Plain main class so the JavaFX launcher check does not reject the classpath run. */
public final class ProbeMain {

    private ProbeMain() {
    }

    public static void main(String[] args) {
        javafx.application.Application.launch(GuiMemoryProbe.class, args);
    }
}
