#include "neural.h"
#include <codecvt>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <locale>
#include <memory>
#include <sstream>

int main(int argc, char** argv) {
    if (argc != 2) return 1;
    std::ifstream f(argv[1], std::ios::binary);
    std::string data((std::istreambuf_iterator<char>(f)), {});
    auto model = std::make_unique<NeuralModel>(data.data(), data.size());
    std::wstring_convert<std::codecvt_utf8_utf16<char16_t>, char16_t> decode;
    std::cout << std::setprecision(10);
    std::string line;
    while (std::getline(std::cin, line)) {
        std::istringstream row(line);
        std::vector<std::u16string> words;
        std::string s;
        while (std::getline(row, s, '\t')) words.push_back(decode.from_bytes(s));
        float scores[9]{};
        if (words.size() > 9) return 2;
        std::cout << model->best(words, scores);
        for (size_t i = 0; i < words.size(); ++i) std::cout << '\t' << scores[i];
        std::cout << '\n';
    }
}
