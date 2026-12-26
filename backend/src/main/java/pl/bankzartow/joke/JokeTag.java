package pl.bankzartow.joke;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Associates a joke with a tag. The pair (joke_id, tag_id) is unique in the DB. */
@Entity
@Table(name = "joke_tag")
class JokeTag {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "joke_id", nullable = false, updatable = false)
    private Long jokeId;

    @Column(name = "tag_id", nullable = false, updatable = false)
    private Long tagId;

    protected JokeTag() {
    }

    JokeTag(Long jokeId, Long tagId) {
        this.jokeId = jokeId;
        this.tagId = tagId;
    }

    Long getId() {
        return id;
    }

    Long getJokeId() {
        return jokeId;
    }

    Long getTagId() {
        return tagId;
    }
}
