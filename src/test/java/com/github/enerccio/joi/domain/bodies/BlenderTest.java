package com.github.enerccio.joi.domain.bodies;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** One Blender at a time; one that yields starts after all that do not, also those that came later. */
class BlenderTest {

    @TempDir
    Path dir;

    @Test
    void theOneThatYieldsGoesLast() throws Exception {
        Path script = dir.resolve("blender.sh");
        Files.writeString(script, "#!/bin/sh\nfor last; do :; done\nsleep 0.6\necho \"$last\"\n");
        script.toFile().setExecutable(true);
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        List<Thread> threads = new ArrayList<>();
        for (String name : List.of("first", "page", "second", "third")) {
            threads.add(Thread.ofVirtual().start(() -> {
                try {
                    Blender.run(script.toString(), script, Path.of(name), dir, order::add, 1, name.equals("page"));
                } catch (Exception e) {
                    order.add(e.toString());
                }
            }));
            Thread.sleep(100);
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertThat(order).containsExactly("first", "second", "third", "page");
    }
}
