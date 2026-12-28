package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.bodies.*;
import com.github.enerccio.joi.domain.collections.ConversionStatus;
import com.github.enerccio.joi.domain.jobs.JoiJobs;
import com.github.enerccio.llm.commons.domain.service.job.JobCallType;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.service.ModelConversionService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ModelConversionServiceImpl implements ModelConversionService, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ModelConversionServiceImpl.class);

    private static final int LOG_LINES = 400;
    private static final long TIMEOUT_MINUTES = 60;

    @Autowired
    private ModelService modelService;

    @Autowired
    private UserService userService;

    @Autowired
    private User currentUser;

    @Autowired
    private Configuration configuration;

    private String blender;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "model-conversion");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<Long> running = ConcurrentHashMap.newKeySet();
    private final Map<Long, List<Listener>> listeners = new ConcurrentHashMap<>();

    /** The Blender executable ({@code joi.blender}); blank for the default. */
    public void setBlender(String blender) {
        this.blender = blender;
    }

    @Override
    public void convert(Model model, Listener listener) throws Exception {
        Model own = modelService.find(model.getId());
        if (own == null || own.getOwner() == null || !own.getOwner().getId().equals(currentUser.getId())) {
            throw new IllegalArgumentException("not a model of the user");
        }
        if (own.fbxToConvert() == null) {
            throw new IllegalStateException(Boolean.TRUE.equals(own.getUploadRemoved())
                    ? "the upload was removed: upload it again to convert" : "the model has no FBX to convert");
        }
        if (!running.add(own.getId())) {
            throw new IllegalStateException("the model is converting already");
        }
        List<Listener> watching = listeners.computeIfAbsent(own.getId(), id -> new CopyOnWriteArrayList<>());
        if (listener != null) {
            watching.add(listener);
        }
        try {
            own.setConversionStatus(ConversionStatus.RUNNING);
            own.setConversionError(null);
            modelService.save(own);
        } catch (Exception e) {
            running.remove(own.getId());
            throw e;
        }
        User user = userService.find(currentUser.getId());
        Long id = own.getId();
        executor.submit(() -> {
            try (ApiRequestAttributes attributes = new ApiRequestAttributes(user, new SessionPoint());
                 InRequestScope _ = new InRequestScope(attributes)) {
                Model finished = null;
                try {
                    finished = JoiJobs.call(JoiJobs.CONVERSION, label(id), JobCallType.OTHER, () -> run(id));
                } catch (Throwable t) {
                    log.error("The conversion of model {} failed", id, t);
                } finally {
                    // no longer running before the watchers hear of the end (they ask isRunning); they hear of it in
                    // the request scope of the user, since ui.access may run them right in this thread
                    running.remove(id);
                    List<Listener> watched = listeners.remove(id);
                    if (finished != null && watched != null) {
                        for (Listener watcher : watched) {
                            try {
                                watcher.finished(finished);
                            } catch (Exception e) {
                                log.debug("A listener of the conversion failed", e);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                running.remove(id);
                listeners.remove(id);
                log.error("The conversion of model {} could not start", id, t);
            }
        });
    }

    @Override
    public boolean isRunning(Model model) {
        return model.getId() != null && running.contains(model.getId());
    }

    @Override
    public Runnable listen(Model model, Listener listener) {
        if (!isRunning(model)) {
            return () -> {
            };
        }
        List<Listener> watching = listeners.computeIfAbsent(model.getId(), id -> new CopyOnWriteArrayList<>());
        watching.add(listener);
        return () -> watching.remove(listener);
    }

    /** The conversion, in the thread of the conversions, as the user. */
    private Model run(Long id) throws Exception {
        Deque<String> tail = new ArrayDeque<>();
        Path work = Files.createDirectories(configuration.getDataFolder().toPath().resolve("work").resolve("conversions"))
                .resolve(id + "-" + System.currentTimeMillis());
        ModelConverter.Result result;
        File vrm = ModelFiles.uploadFile(modelService.uploadFolder(), "model.vrm");
        try {
            Model model = modelService.find(id);
            result = ModelConverter.convert(model, modelService.file(model), work, vrm,
                    new ModelConverter.Options(blender, TIMEOUT_MINUTES, Long.MAX_VALUE, false), line -> emit(id, tail, line));
        } finally {
            FileUtils.deleteQuietly(work.toFile());
        }
        String error = result.error();

        Model model = modelService.find(id);
        if (error == null) {
            try {
                modelService.attachConverted(model, vrm);
            } catch (Exception e) {
                error = "the VRM could not be stored: " + e.getMessage();
                FileUtils.deleteQuietly(vrm);
            }
        }
        model.setConversionStatus(error == null ? ConversionStatus.DONE : ConversionStatus.FAILED);
        model.setConversionError(error);
        if (result.springChains() != null && error == null) {
            String chains = SpringChain.toJson(result.springChains());
            model.setSpringChains(chains);
            model.setAppliedSpringChains(chains);
        }
        model.setConversionReport(result.report());
        model.setConversionLog(String.join("\n", tail));
        return modelService.save(model);
    }

    private void emit(Long id, Deque<String> tail, String line) {
        tail.addLast(line);
        while (tail.size() > LOG_LINES) {
            tail.removeFirst();
        }
        for (Listener listener : listeners.getOrDefault(id, List.of())) {
            try {
                listener.line(line);
            } catch (Exception e) {
                log.debug("A listener of the conversion failed", e);
            }
        }
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }

    /** The name of the job in the log: the model's. */
    private String label(Long id) {
        try {
            return modelService.find(id).getName();
        } catch (Exception e) {
            return "model";
        }
    }
}
