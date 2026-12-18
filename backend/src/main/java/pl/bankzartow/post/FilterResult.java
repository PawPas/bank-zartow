package pl.bankzartow.post;

import java.util.List;

record FilterResult(List<FilteredCandidate> candidates) {

    boolean hasAccepted() {
        return candidates.stream().anyMatch(FilteredCandidate::accepted);
    }
}
