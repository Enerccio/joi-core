package com.github.enerccio.joi.domain.documents;

import com.github.enerccio.joi.domain.model.impl.Joi;

/**
 * How much of a document's text (a PDF of her workspace) is kept and read. A bean the application registers when it has a setting for it;
 * without one, or when it fails, it is {@link #DEFAULT}.
 */
public interface DocumentLimit {

    /** Hundreds of pages. */
    long DEFAULT = 2_000_000;

    /** The most characters of a document of hers. */
    long maxChars(Joi joi) throws Exception;
}
