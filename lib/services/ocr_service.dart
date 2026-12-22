import 'package:google_mlkit_text_recognition/google_mlkit_text_recognition.dart';
import 'package:google_mlkit_translation/google_mlkit_translation.dart';

class OcrTranslationService {
  final TextRecognizer _textRecognizer = TextRecognizer();
  final OnDeviceTranslator _translator = OnDeviceTranslator(
    sourceLanguage: TranslateLanguage.english,
    targetLanguage: TranslateLanguage.japanese,
  );

  Future<String> processImage(String imagePath) async {
    final inputImage = InputImage.fromFilePath(imagePath);
    final RecognizedText recognizedText = await _textRecognizer.processImage(inputImage);

    final String translatedText = await _translator.translateText(recognizedText.text);
    return translatedText;
  }

  void dispose() {
    _textRecognizer.close();
    _translator.close();
  }
}
