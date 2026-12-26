package com.github.enerccio.joi.domain.settings;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

/** The features of the core this application has: what its {@link FeaturesProvider} says, the defaults without one. */
public class CoreFeatures {

    private static final FeaturesProvider DEFAULTS = new FeaturesProvider() {
    };

    @Autowired
    private ObjectProvider<FeaturesProvider> provider;

    private FeaturesProvider features() {
        return provider.getIfAvailable(() -> DEFAULTS);
    }

    /** See {@link FeaturesProvider#privacy()}. */
    public boolean privacy() {
        return features().privacy();
    }

    /** See {@link FeaturesProvider#singleModel()}. */
    public boolean singleModel() {
        return features().singleModel();
    }

    /** See {@link FeaturesProvider#keepsSentMessages()}. */
    public boolean keepsSentMessages() {
        return features().keepsSentMessages();
    }
}
