package com.github.enerccio.joi.domain.settings;

import com.github.enerccio.joi.ui.tabs.CoreTab;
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

    /** Whether the application shows the tab, see {@link FeaturesProvider#hiddenTabs()}. */
    public boolean shows(CoreTab tab) {
        return !features().hiddenTabs().contains(tab);
    }

    /** See {@link FeaturesProvider#keepsSentMessages()}. */
    public boolean keepsSentMessages() {
        return features().keepsSentMessages();
    }
}
