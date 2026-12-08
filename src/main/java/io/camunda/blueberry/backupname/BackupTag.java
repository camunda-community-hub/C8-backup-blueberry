package io.camunda.blueberry.backupname;

/**
 * The information kept about a backup. For the moment only a tag, but the class is the place for more (a description, an author...).
 * It is saved in the cluster variable "blueberry": {"<backupId>": {"tag": "..."}}
 */
public class BackupTag {

    private String tag = "";

    public BackupTag() {
    }

    public BackupTag(String tag) {
        this.tag = tag == null ? "" : tag;
    }

    public String getTag() {
        return tag;
    }

    public void setTag(String tag) {
        this.tag = tag == null ? "" : tag;
    }
}
