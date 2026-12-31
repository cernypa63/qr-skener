using System;

namespace DoplnDoc
{
    internal static class Program
    {
        private static int Main(string[] args)
        {
            return Aplikace.Spust(args, Console.Out, Console.Error);
        }
    }
}
