package com.app.fourscontracting.model.entity;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

public class Project {
    public String id;
    public String name;
    public String breakHours;
    public String locationName = "";
    public int boqCount;
    public List<Boq> boqs = new ArrayList<>();

    public static class Boq {
        public int id;
        public String boqName;
        public String taskName;

        public Boq() {
        }

        public Boq(int id, String boqName, String taskName) {
            this.id = id;
            this.boqName = boqName != null ? boqName.trim() : "";
            this.taskName = taskName != null ? taskName.trim() : "";
        }

        public int getId() {
            return id;
        }

        public String getBoqName() {
            return boqName;
        }

        public String getTaskName() {
            return taskName;
        }
    }

    public Project(String id, String name, String breakHours) {
        this(id, name, breakHours, "");
    }

    public Project(String id, String name, String breakHours, String locationName) {
        this.id = id != null ? id.trim() : "";
        this.name = name != null ? name.trim() : "";
        this.breakHours = breakHours != null ? breakHours.trim() : "";
        this.locationName = locationName != null ? locationName.trim() : "";
    }

    public String getPrimaryBoqName() {
        if (boqs != null && !boqs.isEmpty()) {
            for (Boq b : boqs) {
                if (b != null && b.boqName != null && !b.boqName.isEmpty()) {
                    return b.boqName;
                }
            }
        }
        return name;
    }

    public String getPrimaryTaskName() {
        if (boqs != null && !boqs.isEmpty()) {
            for (Boq b : boqs) {
                if (b != null && b.taskName != null && !b.taskName.isEmpty()) {
                    return b.taskName;
                }
            }
        }
        return "";
    }

    public String getLocationName() {
        return locationName != null ? locationName.trim() : "";
    }

    // This is what shows in the AutoCompleteTextView/Spinner dropdown
    @NonNull
    @Override
    public String toString() {
        if (locationName != null && !locationName.trim().isEmpty()) {
            return locationName.trim();
        }
        if (boqs != null && !boqs.isEmpty()) {
            for (Boq b : boqs) {
                if (b != null && b.boqName != null && !b.boqName.trim().isEmpty()) {
                    return b.boqName.trim();
                }
            }
        }
        return name != null ? name.trim() : "";
    }
}
