package edu.sfsu.app.model;

// One planned step of the adventure. The player must reach the goal
// to move on to the next beat.
public class StoryBeat {

    // What happens in this part of the story
    private String scene;

    // What the player has to do or learn to finish this beat
    private String goal;

    // A concrete lead that points the player toward the goal
    private String hook;

    public StoryBeat() {
    }

    public StoryBeat(String scene, String goal, String hook) {
        this.scene = scene;
        this.goal = goal;
        this.hook = hook;
    }

    public String getScene() {
        return scene;
    }

    public String getGoal() {
        return goal;
    }

    public String getHook() {
        return hook;
    }
}
