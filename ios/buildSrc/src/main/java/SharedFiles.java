import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** The shared files with a {@code @Synchronized}, copied with the lock written out ({@link Locks}). The originals are left out of the compilation. */
public abstract class SharedFiles extends DefaultTask {
    @InputFiles @PathSensitive(PathSensitivity.NAME_ONLY) public abstract ConfigurableFileCollection getFrom();
    @OutputDirectory public abstract DirectoryProperty getInto();

    public static boolean locked(File f) {
        if (!f.getName().endsWith(".kt")) return false;
        try { return Files.readString(f.toPath(), StandardCharsets.UTF_8).contains("@Synchronized"); } catch (IOException e) { throw new RuntimeException(e); }
    }

    @TaskAction public void write() throws IOException {
        File out = getInto().get().getAsFile();
        getProject().delete(out); out.mkdirs();
        for (File f : getFrom().getFiles()) if (locked(f)) Files.writeString(new File(out, f.getName()).toPath(), Locks.wrap(Files.readString(f.toPath())));
    }
}
