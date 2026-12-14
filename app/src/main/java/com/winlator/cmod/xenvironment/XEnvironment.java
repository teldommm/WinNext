package com.winlator.cmod.xenvironment;

import android.content.Context;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.xenvironment.components.PulseAudioComponent;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
public class XEnvironment implements Iterable<EnvironmentComponent> {
    private final Object lifecycle = new Object();
    private volatile boolean stopped;
    private boolean starting;
    private int started;
    private final Context context;
    private final ImageFs imageFs;
    private final ArrayList<EnvironmentComponent> components = new ArrayList<>();
    // Audio suspend and resume can block in pactl and must run in order.
    private final SessionAudioTasks audio = new SessionAudioTasks();

    public XEnvironment(Context context, ImageFs imageFs) {
        this.context = context;
        this.imageFs = imageFs;
    }

    public Context getContext() {
        return context;
    }

    public ImageFs getImageFs() {
        return imageFs;
    }

    public void addComponent(EnvironmentComponent environmentComponent) {
        environmentComponent.environment = this;
        components.add(environmentComponent);
    }

    public <T extends EnvironmentComponent> T getComponent(Class<T> componentClass) {
        for (EnvironmentComponent component : components) {
            if (component.getClass() == componentClass) return componentClass.cast(component);
        }
        return null;
    }

    @Override
    public Iterator<EnvironmentComponent> iterator() {
        return components.iterator();
    }

    public File getTmpDir() {
        File tmpDir = new File(context.getFilesDir(), "tmp");
        if (!tmpDir.isDirectory()) {
            tmpDir.mkdirs();
            FileUtils.chmod(tmpDir, 0771);
        }
        return tmpDir;
    }

    public void startEnvironmentComponents() {
        try {
            synchronized (lifecycle) {
                if (stopped || starting) return;
                starting = true;
                FileUtils.clear(getTmpDir());
            }
            for (EnvironmentComponent component : this) {
                synchronized (lifecycle) {
                    if (stopped) return;
                    ++started; // Also clean up a component whose start fails partway through.
                    component.start();
                }
            }
        } catch (RuntimeException | Error failure) {
            stopEnvironmentComponents();
            throw failure;
        }
    }

    public void stopEnvironmentComponents() {
        stopped = true;
        try {
            if (!audio.cancelAndWait()) {
                android.util.Log.w("XEnvironment", "Audio worker did not stop in time");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        synchronized (lifecycle) {
            while (started > 0) {
                try {
                    components.get(--started).stop();
                } catch (RuntimeException e) {
                    android.util.Log.e("XEnvironment", "Component shutdown failed", e);
                }
            }
        }
    }

    public void setAudioSuspended(boolean suspend) {
        PulseAudioComponent pulseAudio = getComponent(PulseAudioComponent.class);
        if (stopped || pulseAudio == null) return;
        audio.submit(() -> {
            if (suspend) pulseAudio.suspend();
            else pulseAudio.resume();
        });
    }
}
