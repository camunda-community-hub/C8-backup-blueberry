package io.camunda.blueberry.connect.container;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

public interface Container {

    /**
     * Name of the file written, then deleted, to check that Blueberry can write in a folder
     */
    String CHECK_WRITE_FILE = "checkWrite";
    /**
     * An object store has no folder: a folder exists when it has an object. This marker is written when the folder is created
     */
    String FOLDER_MARKER = ".blueberry";

    /**
     * Keep a folder name safe: a relative path, without "..", without leading or trailing slash
     */
    static String cleanFolder(String folderName) {
        if (folderName == null) {
            return "";
        }
        String clean = folderName.trim().replace('\\', '/');
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        for (String part : clean.split("/")) {
            if (part.equals("..")) {
                throw new IllegalArgumentException("Folder name [" + folderName + "] must not contain '..'");
            }
        }
        return clean;
    }

    /**
     * The object key: folder/fileName
     */
    static String key(String folderName, String fileName) {
        String folder = cleanFolder(folderName);
        if (fileName == null || fileName.isBlank() || fileName.contains("/") || fileName.contains("\\") || fileName.equals("..")) {
            throw new IllegalArgumentException("File name [" + fileName + "] must be a simple name");
        }
        return folder.isEmpty() ? fileName : folder + "/" + fileName;
    }

    /**
     * return the type of the container
     *
     * @return the type
     */
    String getType();

    /**
     * getElasticsearcPayload
     *
     * @return the payload, to send to Elasticsearch to create the repository linked to the container
     */
    String getElasticsearchPayload(String basePathInsideContainer);

    /* ******************************************************************** */
    /*  Files: Blueberry's own files (dumps of the secondary storage)         */
    /* ******************************************************************** */

    /**
     * Return information about the container, to display to the user to help him to debug the situation
     *
     * @return
     */
    String getInformation();

    /**
     * @return where the container is: the bucket (GCS, S3), the name of the container (Azure) or the path (filesystem)
     */
    default String getLocation() {
        return "";
    }

    /**
     * @return what is missing in the configuration of the container, null if it is complete
     */
    default String getConfigurationProblem() {
        return null;
    }

    /**
     * Copy a local file in the container. The destination is replaced if it exists. The source is not deleted.
     *
     * @param sourceFile the local file
     * @param folderName the folder in the container
     * @param fileName   the name of the file in the folder
     */
    void copyTo(File sourceFile, String folderName, String fileName) throws IOException;

    /**
     * Copy a file of the container to a local file (replaced if it exists)
     */
    void copyFrom(String folderName, String fileName, File targetFile) throws IOException;

    /**
     * The files of a folder. A folder which does not exist has no file.
     */
    List<ContainerFile> getListBackup(String folderName) throws IOException;

    /**
     * Delete a file of the container. A file which does not exist: nothing to delete.
     *
     * @return true if the file existed
     */
    boolean delete(String folderName, String fileName) throws IOException;

    /**
     * @return true if the folder exists in the container
     */
    boolean folderExists(String folderName) throws IOException;

    /**
     * Create the folder, if it does not exist
     */
    void createFolder(String folderName) throws IOException;

    /**
     * Can Blueberry write in the folder? Write a small file "checkWrite", then delete it.
     *
     * @throws IOException the folder is not writable
     */
    default void checkWrite(String folderName) throws IOException {
        File temp = File.createTempFile("blueberry-checkWrite-" + UUID.randomUUID(), ".tmp");
        try {
            java.nio.file.Files.writeString(temp.toPath(), "checkWrite");
            copyTo(temp, folderName, CHECK_WRITE_FILE);
            delete(folderName, CHECK_WRITE_FILE);
        } finally {
            temp.delete();
        }
    }
}
