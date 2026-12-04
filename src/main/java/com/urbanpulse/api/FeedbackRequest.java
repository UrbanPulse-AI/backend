package com.urbanpulse.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The citizen's verdict on a resolution. {@code resolved=false} reopens and escalates the complaint. */
public class FeedbackRequest {

    @NotNull(message = "rating is required")
    @Min(value = 1, message = "rating must be 1 to 5")
    @Max(value = 5, message = "rating must be 1 to 5")
    private Integer rating;

    @NotNull(message = "say whether the problem is solved")
    private Boolean resolved;

    @Size(max = 1000, message = "comment can be at most 1000 characters")
    private String comment;

    public Integer getRating() {
        return rating;
    }

    public void setRating(Integer rating) {
        this.rating = rating;
    }

    public Boolean getResolved() {
        return resolved;
    }

    public void setResolved(Boolean resolved) {
        this.resolved = resolved;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }
}
