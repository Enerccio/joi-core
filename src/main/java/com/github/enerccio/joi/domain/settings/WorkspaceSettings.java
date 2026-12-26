package com.github.enerccio.joi.domain.settings;

import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;

/**
 * What a workspace may hold, as the administrator decides for the whole installation (Administration → App settings), kept in the object of
 * {@link JoiAppSettings}. Zero or less is the platform's default.
 *
 * @param workspaceMaxFileBytes    the largest text file in a workspace
 * @param workspaceMaxTotalBytes   what all the files of one workspace add up to at most
 * @param workspaceMaxFiles        the most files in one workspace (folders are free)
 * @param workspaceMaxImageBytes   the largest image file
 * @param workspaceMaxArchiveBytes the largest zip file
 */
public record WorkspaceSettings(long workspaceMaxFileBytes, long workspaceMaxTotalBytes, int workspaceMaxFiles, long workspaceMaxImageBytes,
                                long workspaceMaxArchiveBytes) {

    /** The default limits. */
    public static final WorkspaceSettings DEFAULT = new WorkspaceSettings(0, 0, 0, 0, 0);

    /** The settings that say these limits. */
    public static WorkspaceSettings of(WorkspaceLimits limits) {
        return new WorkspaceSettings(limits.maxFileBytes(), limits.maxTotalBytes(), limits.maxFiles(), limits.maxImageBytes(), limits.maxArchiveBytes());
    }

    /** What a workspace may hold: what is set, the platform's default for what is not. */
    public WorkspaceLimits limits() {
        WorkspaceLimits standard = WorkspaceLimits.DEFAULT;
        return new WorkspaceLimits(workspaceMaxFileBytes > 0 ? workspaceMaxFileBytes : standard.maxFileBytes(),
                workspaceMaxTotalBytes > 0 ? workspaceMaxTotalBytes : standard.maxTotalBytes(),
                workspaceMaxFiles > 0 ? workspaceMaxFiles : standard.maxFiles(),
                workspaceMaxImageBytes > 0 ? workspaceMaxImageBytes : standard.maxImageBytes(),
                workspaceMaxArchiveBytes > 0 ? workspaceMaxArchiveBytes : standard.maxArchiveBytes());
    }
}
