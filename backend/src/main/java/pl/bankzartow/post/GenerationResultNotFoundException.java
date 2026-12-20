package pl.bankzartow.post;

class GenerationResultNotFoundException extends RuntimeException {

    GenerationResultNotFoundException() {
        super("Generation result not found or access denied");
    }
}
