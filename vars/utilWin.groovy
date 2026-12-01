/**
 * Windows helpers.
 */

/** Folder name UE5 packages a platform into: Win64 builds go to Windows. */
def platformOutputDir(String platform) {
    return (platform == 'Win64') ? 'Windows' : platform
}
