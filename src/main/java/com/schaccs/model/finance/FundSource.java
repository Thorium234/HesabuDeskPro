package com.schaccs.model.finance;

import java.util.Objects;
import java.util.UUID;

/**
 * A source of school funds, for example government capitation, fund raising or
 * donor grants. School accounts (bank and income accounts) can be linked to a
 * source so the bursar can see which funding stream supports each account.
 */
public class FundSource {

    private final String id;
    private String code;
    private String name;
    private String description;
    private boolean active = true;

    public FundSource() {
        this.id = UUID.randomUUID().toString();
    }

    private FundSource(String id) {
        this.id = id != null ? id : UUID.randomUUID().toString();
    }

    public static FundSource withId(String id) {
        return new FundSource(id);
    }

    public String getId() { return id; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    @Override
    public String toString() {
        return code == null ? name : code + " - " + name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FundSource that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
