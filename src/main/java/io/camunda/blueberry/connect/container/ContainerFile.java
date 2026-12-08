package io.camunda.blueberry.connect.container;

import java.time.Instant;

/**
 * A file in a folder of a container
 *
 * @param name         the name of the file, without the folder
 * @param lastModified when the file was written (null if the container does not say)
 * @param size         size in bytes (-1 if unknown)
 */
public record ContainerFile(String name, Instant lastModified, long size) {
}
