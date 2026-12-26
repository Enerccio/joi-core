package com.github.enerccio.joi.domain.chat;

import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.service.JoiWorkspaceService.Access;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;

import java.util.List;

/**
 * Functions of the application for the files of her workspace, such as handing one to a device. Every bean of this type is asked in every turn, in
 * the order of Spring's {@code @Order}; they stand after the core's file functions and before the ones for images ({@link WorkspaceTools}). The
 * same functions in every turn, as for any {@code TurnToolProvider}.
 */
public interface WorkspaceFunctions {

    /** Its functions, on her workspace as the access sees it. */
    List<FunctionDefinition> functions(Joi joi, Access access) throws Exception;
}
